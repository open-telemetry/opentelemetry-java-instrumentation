/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.micrometer.v1_5;

import static java.util.logging.Level.WARNING;

import io.micrometer.core.instrument.Gauge;
import io.opentelemetry.instrumentation.micrometer.v1_5.internal.MetricCallbackRegistrar;
import io.opentelemetry.javaagent.bootstrap.WeakRefConsumer;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.logging.Logger;
import javax.annotation.Nullable;

final class ClassLoaderScopedCallbackRegistrar implements MetricCallbackRegistrar {

  static final ClassLoaderScopedCallbackRegistrar INSTANCE =
      new ClassLoaderScopedCallbackRegistrar();

  private static final Logger logger =
      Logger.getLogger(ClassLoaderScopedCallbackRegistrar.class.getName());
  private static final String STRONG_REFERENCE_FUNCTION =
      "io.micrometer.core.instrument.StrongReferenceGaugeFunction";
  @Nullable private static final Field strongReferenceDelegate = findStrongReferenceDelegate();

  // Keep callbacks alive with the instrumentation module, not with the SDK.
  private static final Set<Consumer<?>> retainedCallbacks =
      Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));
  private static final ClassValue<Set<Consumer<?>>> applicationCallbacks =
      new ClassValue<Set<Consumer<?>>>() {
        @Override
        protected Set<Consumer<?>> computeValue(Class<?> type) {
          return Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));
        }
      };

  private ClassLoaderScopedCallbackRegistrar() {}

  @Override
  public <T> AutoCloseable register(
      Consumer<T> callback, Function<Consumer<T>, AutoCloseable> buildWithCallback) {
    return registerOwnedCallback(callback, retainedCallbacks, buildWithCallback);
  }

  @Override
  public <T> AutoCloseable register(
      Consumer<T> callback,
      Class<?> micrometerClass,
      Class<?> functionClass,
      Function<Consumer<T>, AutoCloseable> buildWithCallback) {
    Class<?> ownerClass = applicationOwner(micrometerClass, functionClass);
    return registerOwnedCallback(
        callback, callbacksFor(micrometerClass, ownerClass), buildWithCallback);
  }

  @Override
  public <T> AutoCloseable registerGauge(
      Consumer<T> callback,
      Class<?> micrometerClass,
      @Nullable Object measuredObject,
      Object function,
      Function<Consumer<T>, AutoCloseable> buildWithCallback) {
    Class<?> ownerClass = micrometerClass;
    Class<?> functionClass = function.getClass();
    if (functionClass.getName().equals(STRONG_REFERENCE_FUNCTION)
        && functionClass.getClassLoader() == micrometerClass.getClassLoader()) {
      // The wrapper holds the measured object strongly, which can be an application supplier.
      if (measuredObject != null) {
        ownerClass = applicationOwner(ownerClass, measuredObject.getClass());
      }
      if (strongReferenceDelegate != null) {
        try {
          Object delegate = strongReferenceDelegate.get(function);
          if (delegate != null) {
            ownerClass = applicationOwner(ownerClass, delegate.getClass());
          }
        } catch (IllegalAccessException e) {
          logger.log(WARNING, "Unable to inspect Micrometer gauge function", e);
        }
      }
    } else {
      ownerClass = applicationOwner(ownerClass, functionClass);
    }
    return registerOwnedCallback(
        callback, callbacksFor(micrometerClass, ownerClass), buildWithCallback);
  }

  private static <T> AutoCloseable registerOwnedCallback(
      Consumer<T> callback,
      Set<Consumer<?>> ownerCallbacks,
      Function<Consumer<T>, AutoCloseable> buildWithCallback) {
    WeakReference<Consumer<T>> callbackRef = new WeakReference<>(callback);
    WeakReference<Set<Consumer<?>>> ownerCallbacksRef = new WeakReference<>(ownerCallbacks);
    WeakRefConsumer<T> weakCallback = new WeakRefConsumer<>(callbackRef);
    AutoCloseable sdkHandle = buildWithCallback.apply(weakCallback);
    weakCallback.closeWhenCollected(sdkHandle);
    ownerCallbacks.add(callback);
    return () -> closeAndReleaseCallback(sdkHandle, callbackRef, ownerCallbacksRef);
  }

  private static void closeAndReleaseCallback(
      AutoCloseable sdkHandle,
      WeakReference<? extends Consumer<?>> callbackRef,
      WeakReference<Set<Consumer<?>>> ownerCallbacksRef)
      throws Exception {
    try {
      sdkHandle.close();
    } finally {
      Consumer<?> callback = callbackRef.get();
      Set<Consumer<?>> ownerCallbacks = ownerCallbacksRef.get();
      if (callback != null && ownerCallbacks != null) {
        ownerCallbacks.remove(callback);
      }
    }
  }

  private static Set<Consumer<?>> callbacksFor(Class<?> micrometerClass, Class<?> ownerClass) {
    return ownerClass == micrometerClass ? retainedCallbacks : applicationCallbacks.get(ownerClass);
  }

  private static Class<?> applicationOwner(Class<?> ownerClass, Class<?> functionClass) {
    ClassLoader ownerLoader = ownerClass.getClassLoader();
    ClassLoader functionLoader = functionClass.getClassLoader();
    if (functionLoader == null || functionLoader == ownerLoader) {
      return ownerClass;
    }
    ClassLoader parent = functionLoader.getParent();
    while (parent != null && parent != ownerLoader) {
      parent = parent.getParent();
    }
    if (parent == ownerLoader) {
      return functionClass;
    }

    // Loaders can delegate to Micrometer outside their parent chain.
    try {
      if (Class.forName(ownerClass.getName(), false, functionLoader) == ownerClass) {
        return functionClass;
      }
    } catch (ClassNotFoundException ignored) {
      // The function's loader cannot see the owner.
    } catch (LinkageError | SecurityException e) {
      logger.log(WARNING, "Unable to resolve Micrometer callback owner", e);
    }
    return ownerClass;
  }

  @Nullable
  private static Field findStrongReferenceDelegate() {
    try {
      Class<?> wrapper =
          Class.forName(STRONG_REFERENCE_FUNCTION, false, Gauge.class.getClassLoader());
      Field field = wrapper.getDeclaredField("f");
      field.setAccessible(true);
      return field;
    } catch (ReflectiveOperationException | RuntimeException e) {
      logger.log(WARNING, "Unable to inspect Micrometer gauge function", e);
      return null;
    }
  }
}
