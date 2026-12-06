/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.resilience4j.circuitbreaker.v2_0;

import static io.opentelemetry.javaagent.instrumentation.resilience4j.circuitbreaker.v2_0.Resilience4jCircuitBreakerSingletons.instrumenter;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.core.functions.CheckedSupplier;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;

/**
 * Reports each call through a decorated supplier as a span. The outcome is based only on whether
 * the decorated call returns or throws; results that the circuit breaker records as failures
 * through its {@code recordResult} predicate still return normally and are reported as {@code
 * success}.
 */
public final class TracingCheckedSupplier<T> implements CheckedSupplier<T> {

  private final CircuitBreaker circuitBreaker;
  private final CheckedSupplier<T> delegate;

  public static <T> CheckedSupplier<T> wrap(
      CircuitBreaker circuitBreaker, CheckedSupplier<T> delegate) {
    return new TracingCheckedSupplier<>(circuitBreaker, delegate);
  }

  private TracingCheckedSupplier(CircuitBreaker circuitBreaker, CheckedSupplier<T> delegate) {
    this.circuitBreaker = circuitBreaker;
    this.delegate = delegate;
  }

  @Override
  public T get() throws Throwable {
    Context parentContext = Context.current();
    if (!Span.fromContext(parentContext).getSpanContext().isValid()) {
      // Circuit breaker spans are internal and noisy without an existing trace.
      return delegate.get();
    }
    Resilience4jCircuitBreakerRequest request =
        Resilience4jCircuitBreakerRequest.create(circuitBreaker);
    if (!instrumenter().shouldStart(parentContext, request)) {
      return delegate.get();
    }

    Context context = instrumenter().start(parentContext, request);
    T result;
    try (Scope ignored = context.makeCurrent()) {
      result = delegate.get();
    } catch (Throwable throwable) {
      instrumenter().end(context, request, outcome(throwable), throwable);
      throw throwable;
    }
    instrumenter().end(context, request, CircuitBreakerOutcome.SUCCESS, null);
    return result;
  }

  // Resilience4j throws CallNotPermittedException from acquirePermission() before the supplied
  // code runs. The same exception thrown by a nested circuit breaker inside that code is a
  // downstream failure of this call, so only an exception naming this breaker is a rejection.
  private String outcome(Throwable throwable) {
    if (throwable instanceof CallNotPermittedException rejection
        && circuitBreaker.getName().equals(rejection.getCausingCircuitBreakerName())) {
      return CircuitBreakerOutcome.REJECTED;
    }
    return CircuitBreakerOutcome.FAILURE;
  }
}
