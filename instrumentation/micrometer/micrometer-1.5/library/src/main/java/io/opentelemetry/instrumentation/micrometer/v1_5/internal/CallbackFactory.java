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
public class CallbackFactory {

  // The agent overrides this so that the SDK holds the callback only weakly.
  public <T> AutoCloseable register(
      Function<Consumer<T>, ? extends AutoCloseable> register, Consumer<T> callback) {
    return register.apply(callback);
  }
}
