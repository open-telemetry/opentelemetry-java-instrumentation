/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.micrometer.v1_5.internal;

import java.util.function.Consumer;
import java.util.function.Function;
import javax.annotation.Nullable;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public interface MetricCallbackRegistrar {

  <T> AutoCloseable register(
      Consumer<T> callback, Function<Consumer<T>, AutoCloseable> buildWithCallback);

  default <T> AutoCloseable register(
      Consumer<T> callback,
      Class<?> micrometerClass,
      Class<?> functionClass,
      Function<Consumer<T>, AutoCloseable> buildWithCallback) {
    return register(callback, buildWithCallback);
  }

  default <T> AutoCloseable registerGauge(
      Consumer<T> callback,
      Class<?> micrometerClass,
      @Nullable Object measuredObject,
      Object function,
      Function<Consumer<T>, AutoCloseable> buildWithCallback) {
    return register(callback, micrometerClass, function.getClass(), buildWithCallback);
  }

  static MetricCallbackRegistrar direct() {
    return Direct.INSTANCE;
  }

  /**
   * This class is internal and is hence not for public use. Its APIs are unstable and can change at
   * any time.
   */
  final class Direct implements MetricCallbackRegistrar {

    private static final Direct INSTANCE = new Direct();

    @Override
    public <T> AutoCloseable register(
        Consumer<T> callback, Function<Consumer<T>, AutoCloseable> buildWithCallback) {
      return buildWithCallback.apply(callback);
    }

    private Direct() {}
  }
}
