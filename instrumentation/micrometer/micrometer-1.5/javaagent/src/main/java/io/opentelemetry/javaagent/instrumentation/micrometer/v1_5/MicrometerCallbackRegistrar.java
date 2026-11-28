/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.micrometer.v1_5;

import static java.util.logging.Level.WARNING;

import io.micrometer.core.instrument.Gauge;
import io.opentelemetry.instrumentation.micrometer.v1_5.internal.ObservableCallbackRegistrar;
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

final class MicrometerCallbackRegistrar implements ObservableCallbackRegistrar {

  static final MicrometerCallbackRegistrar INSTANCE = new MicrometerCallbackRegistrar();

  private static final Logger logger =
      Logger.getLogger(MicrometerCallbackRegistrar.class.getName());
  private static final String STRONG_REFERENCE_FUNCTION =
      "io.micrometer.core.instrument.StrongReferenceGaugeFunction";
  @Nullable private static final Field strongReferenceDelegate = findStrongReferenceDelegate();

  private static final ClassValue<Set<Consumer<?>>> callbacks =
      new ClassValue<Set<Consumer<?>>>() {
        @Override
        protected Set<Consumer<?>> computeValue(Class<?> type) {
          return Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));
        }
      };

  @Override
  public <T, H extends AutoCloseable> Registration<H> register(
      Consumer<T> callback,
      Class<?> ownerClass,
      Class<?> functionClass,
      Function<Consumer<T>, H> buildWithCallback) {
    return register(callback, childOwner(ownerClass, functionClass), buildWithCallback);
  }

  @Override
  public <T, H extends AutoCloseable> Registration<H> register(
      Consumer<T> callback, Class<?> ownerClass, Function<Consumer<T>, H> buildWithCallback) {
    callbacks.get(ownerClass).add(callback);

    WeakRefConsumer<T> weakCallback = new WeakRefConsumer<>(new WeakReference<>(callback));
    CallbackToken token = new CallbackToken(ownerClass, callback);
    try {
      H instrument = buildWithCallback.apply(weakCallback);
      weakCallback.closeWhenCollected(instrument);
      return new Registration<>(instrument, token::release);
    } catch (RuntimeException | Error e) {
      token.release();
      throw e;
    }
  }

  @Override
  public <T, H extends AutoCloseable> Registration<H> registerGauge(
      Consumer<T> callback,
      Class<?> ownerClass,
      @Nullable Object measuredObject,
      Object function,
      Function<Consumer<T>, H> buildWithCallback) {
    Class<?> functionClass = function.getClass();
    if (functionClass.getName().equals(STRONG_REFERENCE_FUNCTION)
        && functionClass.getClassLoader() == ownerClass.getClassLoader()) {
      // The wrapper strongly owns the measured object, including a supplier passed to
      // Gauge.builder.
      if (measuredObject != null) {
        ownerClass = childOwner(ownerClass, measuredObject.getClass());
      }
      if (strongReferenceDelegate != null) {
        try {
          Object delegate = strongReferenceDelegate.get(function);
          if (delegate != null) {
            ownerClass = childOwner(ownerClass, delegate.getClass());
          }
        } catch (IllegalAccessException e) {
          logger.log(WARNING, "Unable to inspect Micrometer gauge function", e);
        }
      }
    } else {
      ownerClass = childOwner(ownerClass, functionClass);
    }
    return register(callback, ownerClass, buildWithCallback);
  }

  private static Class<?> childOwner(Class<?> ownerClass, Class<?> functionClass) {
    ClassLoader ownerLoader = ownerClass.getClassLoader();
    // Keep callbacks for child applications on their own loader, not on shared Micrometer.
    ClassLoader loader = functionClass.getClassLoader();
    while (loader != null && loader != ownerLoader) {
      loader = loader.getParent();
      if (loader == ownerLoader) {
        return functionClass;
      }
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

  private static final class CallbackToken {

    private final WeakReference<Class<?>> ownerClass;
    private final WeakReference<Consumer<?>> callback;

    private CallbackToken(Class<?> ownerClass, Consumer<?> callback) {
      this.ownerClass = new WeakReference<>(ownerClass);
      this.callback = new WeakReference<>(callback);
    }

    private void release() {
      Class<?> ownerClass = this.ownerClass.get();
      Consumer<?> callback = this.callback.get();
      if (ownerClass != null && callback != null) {
        callbacks.get(ownerClass).remove(callback);
      }
    }
  }

  private MicrometerCallbackRegistrar() {}
}
