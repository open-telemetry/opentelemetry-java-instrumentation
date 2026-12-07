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
import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;

/**
 * Reports each call through a decorated supplier as a span. The outcome is based only on whether
 * the decorated call returns or throws; results that the circuit breaker records as failures
 * through its {@code recordResult} predicate still return normally and are reported as {@code
 * success}.
 *
 * <p>Resilience4j acquires permission before running the protected call, so a decorated call that
 * throws {@code CallNotPermittedException} without entering its {@link ProtectedCall} was rejected
 * by this circuit breaker. Anything else is a failure of this call, including a {@code
 * CallNotPermittedException} from a nested or same-named circuit breaker entered by the protected
 * call, and an exception from the configured timestamp function, which runs after permission is
 * acquired but before the protected call.
 */
public final class TracingCheckedSupplier<T> implements CheckedSupplier<T> {

  // The attempt whose protected call runs next on this thread. Nested decorated calls save and
  // restore the enclosing attempt around their own.
  private static final ScopedThreadValue<Attempt> currentAttempt = new ScopedThreadValue<>();

  private final CircuitBreaker circuitBreaker;
  private final ProtectedCall<T> protectedCall;
  private final CheckedSupplier<T> delegate;

  public static <T> CheckedSupplier<T> wrap(
      CircuitBreaker circuitBreaker, ProtectedCall<T> protectedCall, CheckedSupplier<T> delegate) {
    return new TracingCheckedSupplier<>(circuitBreaker, protectedCall, delegate);
  }

  private TracingCheckedSupplier(
      CircuitBreaker circuitBreaker, ProtectedCall<T> protectedCall, CheckedSupplier<T> delegate) {
    this.circuitBreaker = circuitBreaker;
    this.protectedCall = protectedCall;
    this.delegate = delegate;
  }

  static void markEntered(ProtectedCall<?> protectedCall) {
    Attempt attempt = currentAttempt.get();
    if (attempt != null && attempt.protectedCall == protectedCall) {
      attempt.entered = true;
    }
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
    Attempt attempt = new Attempt(protectedCall);
    Attempt enclosingAttempt = currentAttempt.set(attempt);
    T result;
    try (Scope ignored = context.makeCurrent()) {
      result = delegate.get();
    } catch (Throwable throwable) {
      currentAttempt.restore(enclosingAttempt);
      instrumenter().end(context, request, outcome(attempt, throwable), throwable);
      throw throwable;
    }
    currentAttempt.restore(enclosingAttempt);
    instrumenter().end(context, request, CircuitBreakerOutcome.SUCCESS, null);
    return result;
  }

  private static String outcome(Attempt attempt, Throwable throwable) {
    if (!attempt.entered && throwable instanceof CallNotPermittedException) {
      return CircuitBreakerOutcome.REJECTED;
    }
    return CircuitBreakerOutcome.FAILURE;
  }

  private static final class Attempt {
    private final ProtectedCall<?> protectedCall;
    // Written and read on the attempt's own thread.
    private boolean entered;

    private Attempt(ProtectedCall<?> protectedCall) {
      this.protectedCall = protectedCall;
    }
  }
}
