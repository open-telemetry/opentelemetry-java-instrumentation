/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.micrometer.v1_5.internal;

import java.util.function.Consumer;
import java.util.function.Function;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public interface ObservableCallbackRegistrar {

  <T> AutoCloseable register(
      Consumer<T> callback, Function<Consumer<T>, AutoCloseable> buildWithCallback);

  static ObservableCallbackRegistrar direct() {
    return Direct.INSTANCE;
  }

  /**
   * This class is internal and is hence not for public use. Its APIs are unstable and can change at
   * any time.
   */
  final class Direct implements ObservableCallbackRegistrar {

    private static final Direct INSTANCE = new Direct();

    @Override
    public <T> AutoCloseable register(
        Consumer<T> callback, Function<Consumer<T>, AutoCloseable> buildWithCallback) {
      return buildWithCallback.apply(callback);
    }

    private Direct() {}
  }
}
