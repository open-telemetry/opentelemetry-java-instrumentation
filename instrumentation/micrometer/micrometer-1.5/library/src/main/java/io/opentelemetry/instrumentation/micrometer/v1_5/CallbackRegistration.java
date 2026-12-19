/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.micrometer.v1_5;

import io.opentelemetry.instrumentation.micrometer.v1_5.internal.CallbackFactory;
import java.util.function.Consumer;
import java.util.function.Function;

// Owned by the Micrometer meter, not the SDK, so callbacks stay alive only with their owner.
final class CallbackRegistration<T> implements Consumer<T>, AutoCloseable {

  private final Consumer<T> callback;
  private final AutoCloseable instrument;

  CallbackRegistration(
      Function<Consumer<T>, ? extends AutoCloseable> register,
      Consumer<T> callback,
      CallbackFactory callbackFactory) {
    this.callback = callback;
    instrument = register.apply(callbackFactory.wrap(this));
  }

  @Override
  public void accept(T measurement) {
    callback.accept(measurement);
  }

  @Override
  public void close() {
    try {
      instrument.close();
    } catch (Exception e) {
      throw new IllegalStateException("SDK instruments should never throw on close()", e);
    }
  }
}
