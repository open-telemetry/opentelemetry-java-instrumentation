/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.resilience4j.circuitbreaker.v2_0;

/** Outcome of a decorated call, reported as the instrumenter response. */
final class CircuitBreakerOutcome {

  /** The decorated call returned normally. */
  static final String SUCCESS = "success";

  /** The decorated call threw. */
  static final String FAILURE = "failure";

  /** This circuit breaker did not permit the call. */
  static final String REJECTED = "rejected";

  private CircuitBreakerOutcome() {}
}
