/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.resilience4j.circuitbreaker.v2_0;

import io.github.resilience4j.core.functions.CheckedSupplier;

/**
 * The call protected by a circuit breaker. Marks the attempt running on the thread as having
 * entered the protected call, so that an exception thrown earlier, by the circuit breaker refusing
 * permission, can be told from one thrown by the protected call.
 */
public final class ProtectedCall<T> implements CheckedSupplier<T> {

  private final CheckedSupplier<T> delegate;

  public static <T> ProtectedCall<T> wrap(CheckedSupplier<T> delegate) {
    return new ProtectedCall<>(delegate);
  }

  private ProtectedCall(CheckedSupplier<T> delegate) {
    this.delegate = delegate;
  }

  @Override
  public T get() throws Throwable {
    TracingCheckedSupplier.markEntered(this);
    return delegate.get();
  }
}
