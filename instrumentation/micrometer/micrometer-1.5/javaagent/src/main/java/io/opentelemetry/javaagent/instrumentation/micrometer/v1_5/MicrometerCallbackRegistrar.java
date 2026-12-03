/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.micrometer.v1_5;

import io.opentelemetry.instrumentation.micrometer.v1_5.internal.ObservableCallbackRegistrar;
import io.opentelemetry.javaagent.bootstrap.WeakRefConsumer;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

final class MicrometerCallbackRegistrar implements ObservableCallbackRegistrar {

  static final MicrometerCallbackRegistrar INSTANCE = new MicrometerCallbackRegistrar();

  // The owner class keeps callbacks alive without a strong reference from the SDK.
  private static final ClassValue<Set<Consumer<?>>> callbacks =
      new ClassValue<Set<Consumer<?>>>() {
        @Override
        protected Set<Consumer<?>> computeValue(Class<?> type) {
          return Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));
        }
      };

  @Override
  public <T, H extends AutoCloseable> AutoCloseable register(
      Consumer<T> callback,
      Class<?> ownerClass,
      Class<?> functionClass,
      Function<Consumer<T>, H> buildWithCallback) {
    return register(callback, childOwner(ownerClass, functionClass), buildWithCallback);
  }

  @Override
  public <T, H extends AutoCloseable> AutoCloseable register(
      Consumer<T> callback, Class<?> ownerClass, Function<Consumer<T>, H> buildWithCallback) {
    Set<Consumer<?>> ownerCallbacks = callbacks.get(ownerClass);
    ownerCallbacks.add(callback);

    WeakReference<Consumer<T>> callbackRef = new WeakReference<>(callback);
    WeakReference<Set<Consumer<?>>> ownerCallbacksRef = new WeakReference<>(ownerCallbacks);
    WeakRefConsumer<T> weakCallback = new WeakRefConsumer<>(callbackRef);
    try {
      H instrument = buildWithCallback.apply(weakCallback);
      weakCallback.closeWhenCollected(instrument);
      return () -> {
        try {
          instrument.close();
        } finally {
          removeCallback(ownerCallbacksRef, callbackRef);
        }
      };
    } catch (RuntimeException | Error e) {
      ownerCallbacks.remove(callback);
      throw e;
    }
  }

  private static void removeCallback(
      WeakReference<Set<Consumer<?>>> ownerCallbacksRef,
      WeakReference<? extends Consumer<?>> callbackRef) {
    Set<Consumer<?>> ownerCallbacks = ownerCallbacksRef.get();
    Consumer<?> callback = callbackRef.get();
    if (ownerCallbacks != null && callback != null) {
      ownerCallbacks.remove(callback);
    }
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

  private MicrometerCallbackRegistrar() {}
}
