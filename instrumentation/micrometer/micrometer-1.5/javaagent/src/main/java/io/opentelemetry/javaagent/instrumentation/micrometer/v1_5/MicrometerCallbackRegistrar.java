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

  // Keep callbacks alive with the instrumentation module, not with the SDK.
  private static final Set<Consumer<?>> callbacks =
      Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));

  private MicrometerCallbackRegistrar() {}

  @Override
  public <T, H extends AutoCloseable> AutoCloseable register(
      Consumer<T> callback, Function<Consumer<T>, H> buildWithCallback) {
    WeakReference<Consumer<T>> callbackRef = new WeakReference<>(callback);
    WeakRefConsumer<T> weakCallback = new WeakRefConsumer<>(callbackRef);
    callbacks.add(callback);
    try {
      H instrument = buildWithCallback.apply(weakCallback);
      weakCallback.closeWhenCollected(instrument);
      return () -> {
        try {
          instrument.close();
        } finally {
          Consumer<T> registeredCallback = callbackRef.get();
          if (registeredCallback != null) {
            callbacks.remove(registeredCallback);
          }
        }
      };
    } catch (RuntimeException | Error e) {
      callbacks.remove(callback);
      throw e;
    }
  }
}
