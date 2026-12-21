/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.micrometer.v1_5;

import io.opentelemetry.instrumentation.micrometer.v1_5.internal.CallbackFactory;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.annotation.Nullable;

// The Micrometer meter keeps this callback alive even when the SDK only holds it weakly.
final class CallbackRegistration<T> implements Consumer<T>, AutoCloseable {

  @Nullable private volatile Consumer<T> callback;
  private final AutoCloseable instrument;

  CallbackRegistration(
      Function<Consumer<T>, ? extends AutoCloseable> register,
      Consumer<T> callback,
      CallbackFactory callbackFactory) {
    this.callback = callback;
    instrument = callbackFactory.register(register, this);
  }

  @Override
  public void accept(T measurement) {
    Consumer<T> current = callback;
    if (current != null) {
      current.accept(measurement);
    }
  }

  @Override
  public void close() throws Exception {
    try {
      instrument.close();
    } finally {
      callback = null;
    }
  }
}
