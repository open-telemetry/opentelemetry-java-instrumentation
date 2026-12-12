/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.resilience4j.circuitbreaker.v2_0;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.core.functions.CheckedSupplier;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class Resilience4jCircuitBreakerTest {

  private static final boolean EXPERIMENTAL_ATTRIBUTES =
      Boolean.getBoolean(
          "otel.instrumentation.resilience4j-circuitbreaker.experimental-span-attributes");

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void createsCircuitBreakerSpanWhenCallSucceeds() throws Throwable {
    CircuitBreaker circuitBreaker = CircuitBreaker.ofDefaults("test-circuit-breaker");

    String result =
        testing.runWithSpan("parent", () -> circuitBreaker.executeCheckedSupplier(() -> "ok"));

    assertThat(result).isEqualTo("ok");
    assertCircuitBreakerSpan("closed", "success");
  }

  @Test
  void circuitBreakerSpanIsParentOfProtectedOperationSpans() throws Throwable {
    CircuitBreaker circuitBreaker = CircuitBreaker.ofDefaults("test-circuit-breaker");
    CheckedSupplier<String> supplier =
        CircuitBreaker.decorateCheckedSupplier(
            circuitBreaker, () -> testing.runWithSpan("protected-operation", () -> "ok"));

    String result = testing.runWithSpan("parent", supplier::get);

    assertThat(result).isEqualTo("ok");
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasKind(SpanKind.INTERNAL).hasNoParent(),
            span ->
                span.hasName("CircuitBreaker test-circuit-breaker")
                    .hasKind(SpanKind.INTERNAL)
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(
                        equalTo(
                            stringKey("resilience4j.circuit_breaker.name"),
                            experimental("test-circuit-breaker")),
                        equalTo(
                            stringKey("resilience4j.circuit_breaker.state"),
                            experimental("closed")),
                        equalTo(
                            stringKey("resilience4j.circuit_breaker.outcome"),
                            experimental("success"))),
            span ->
                span.hasName("protected-operation")
                    .hasKind(SpanKind.INTERNAL)
                    .hasParent(trace.getSpan(1))));
  }

  @Test
  void createsFailureSpanWhenCallThrowsCheckedException() {
    CircuitBreaker circuitBreaker = CircuitBreaker.ofDefaults("test-circuit-breaker");
    IOException exception = new IOException("boom");

    Throwable thrown =
        catchThrowable(() ->
            testing.runWithSpan(
                "parent",
                () ->
                    circuitBreaker.executeCheckedSupplier(() -> {
                      throw exception;
                    })));

    assertThat(thrown).isSameAs(exception);
    assertCircuitBreakerSpan("closed", "failure", exception);
  }

  @Test
  void createsFailureSpanWhenCallThrowsError() {
    CircuitBreaker circuitBreaker = CircuitBreaker.ofDefaults("test-circuit-breaker");
    // Resilience4j only reports Exception subclasses to the breaker; an Error still fails the call.
    AssertionError error = new AssertionError("boom");

    Throwable thrown =
        catchThrowable(() ->
            testing.runWithSpan(
                "parent",
                () ->
                    circuitBreaker.executeCheckedSupplier(() -> {
                      throw error;
                    })));

    assertThat(thrown).isSameAs(error);
    assertCircuitBreakerSpan("closed", "failure", error);
  }

  @Test
  void createsFailureSpanWhenIgnoredExceptionIsThrown() {
    CircuitBreakerConfig config =
        CircuitBreakerConfig.custom().ignoreExceptions(IllegalArgumentException.class).build();
    CircuitBreaker circuitBreaker = CircuitBreaker.of("test-circuit-breaker", config);
    IllegalArgumentException exception = new IllegalArgumentException("boom");

    Throwable thrown =
        catchThrowable(() ->
            testing.runWithSpan(
                "parent",
                () ->
                    circuitBreaker.executeCheckedSupplier(() -> {
                      throw exception;
                    })));

    assertThat(thrown).isSameAs(exception);
    assertCircuitBreakerSpan("closed", "failure", exception);
  }

  @Test
  void createsSuccessSpanWhenResultIsRecordedAsFailure() throws Throwable {
    CircuitBreakerConfig config = CircuitBreakerConfig.custom().recordResult("bad"::equals).build();
    CircuitBreaker circuitBreaker = CircuitBreaker.of("test-circuit-breaker", config);

    String result =
        testing.runWithSpan("parent", () -> circuitBreaker.executeCheckedSupplier(() -> "bad"));

    // The breaker records the result as a failure, but the call itself returns normally.
    assertThat(result).isEqualTo("bad");
    assertCircuitBreakerSpan("closed", "success");
  }

  @Test
  void createsFailureSpanWhenTimestampFunctionThrows() {
    // Resilience4j reads the timestamp after acquiring permission but before the protected call.
    IllegalStateException exception = new IllegalStateException("boom");
    CircuitBreakerConfig config =
        CircuitBreakerConfig.custom()
            .currentTimestampFunction(
                clock -> {
                  throw exception;
                },
                MILLISECONDS)
            .build();
    CircuitBreaker circuitBreaker = CircuitBreaker.of("test-circuit-breaker", config);

    Throwable thrown =
        catchThrowable(() ->
            testing.runWithSpan("parent", () -> circuitBreaker.executeCheckedSupplier(() -> "ok")));

    assertThat(thrown).isSameAs(exception);
    assertCircuitBreakerSpan("closed", "failure", exception);
  }

  @Test
  void createsRejectedSpanWhenCallIsNotPermitted() {
    CircuitBreaker circuitBreaker = CircuitBreaker.ofDefaults("test-circuit-breaker");
    circuitBreaker.transitionToOpenState();

    Throwable thrown =
        catchThrowable(() ->
            testing.runWithSpan("parent", () -> circuitBreaker.executeCheckedSupplier(() -> "ok")));

    assertThat(thrown).isInstanceOf(CallNotPermittedException.class);
    assertCircuitBreakerSpan("open", "rejected", thrown);
  }

  @Test
  void createsFailureSpanWhenNestedCircuitBreakerRejectsCall() {
    CircuitBreaker outer = CircuitBreaker.ofDefaults("outer");
    CircuitBreaker inner = CircuitBreaker.ofDefaults("inner");
    inner.transitionToOpenState();

    Throwable thrown =
        catchThrowable(() ->
            testing.runWithSpan(
                "parent",
                () ->
                    outer.executeCheckedSupplier(() -> inner.executeCheckedSupplier(() -> "ok"))));

    assertThat(thrown).isInstanceOf(CallNotPermittedException.class);
    assertNestedCircuitBreakerSpans("outer", "inner", thrown);
  }

  @Test
  void createsFailureSpanWhenNestedCircuitBreakerWithSameNameRejectsCall() {
    // CircuitBreaker.ofDefaults creates a distinct instance for each call, even with the same name.
    CircuitBreaker outer = CircuitBreaker.ofDefaults("test-circuit-breaker");
    CircuitBreaker inner = CircuitBreaker.ofDefaults("test-circuit-breaker");
    inner.transitionToOpenState();

    Throwable thrown =
        catchThrowable(() ->
            testing.runWithSpan(
                "parent",
                () ->
                    outer.executeCheckedSupplier(() -> inner.executeCheckedSupplier(() -> "ok"))));

    assertThat(thrown).isInstanceOf(CallNotPermittedException.class);
    assertNestedCircuitBreakerSpans("test-circuit-breaker", "test-circuit-breaker", thrown);
  }

  @Test
  void createsFailureSpanWhenSameCircuitBreakerRejectsNestedCall() {
    CircuitBreaker circuitBreaker = CircuitBreaker.ofDefaults("test-circuit-breaker");

    Throwable thrown =
        catchThrowable(() ->
            testing.runWithSpan(
                "parent",
                () ->
                    circuitBreaker.executeCheckedSupplier(() -> {
                      // The breaker opens while the permitted outer call is running.
                      circuitBreaker.transitionToOpenState();
                      return circuitBreaker.executeCheckedSupplier(() -> "ok");
                    })));

    assertThat(thrown).isInstanceOf(CallNotPermittedException.class);
    assertNestedCircuitBreakerSpans("test-circuit-breaker", "test-circuit-breaker", thrown);
  }

  @Test
  void doesNotCreateSpanForDirectPermissionAndCompletionCalls() {
    CircuitBreaker circuitBreaker = CircuitBreaker.ofDefaults("test-circuit-breaker");

    testing.runWithSpan(
        "parent",
        () -> {
          circuitBreaker.acquirePermission();
          circuitBreaker.onSuccess(1L, MILLISECONDS);
        });

    testing.waitAndAssertTraces(
        trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("parent")));
  }

  @Test
  void doesNotCreateSpanWithoutActiveSpan() throws Throwable {
    CircuitBreaker circuitBreaker = CircuitBreaker.ofDefaults("test-circuit-breaker");

    assertThat(circuitBreaker.executeCheckedSupplier(() -> "ok")).isEqualTo("ok");

    assertThat(testing.spans()).isEmpty();
  }

  // The permitted outer call fails with the rejection thrown by the nested call.
  private static void assertNestedCircuitBreakerSpans(
      String outerName, String innerName, Throwable rejection) {
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasKind(SpanKind.INTERNAL).hasNoParent(),
            span ->
                span.hasName("CircuitBreaker " + outerName)
                    .hasKind(SpanKind.INTERNAL)
                    .hasParent(trace.getSpan(0))
                    .hasStatus(StatusData.error())
                    .hasException(rejection)
                    .hasAttributesSatisfyingExactly(
                        equalTo(
                            stringKey("resilience4j.circuit_breaker.name"),
                            experimental(outerName)),
                        equalTo(
                            stringKey("resilience4j.circuit_breaker.state"),
                            experimental("closed")),
                        equalTo(
                            stringKey("resilience4j.circuit_breaker.outcome"),
                            experimental("failure"))),
            span ->
                span.hasName("CircuitBreaker " + innerName)
                    .hasKind(SpanKind.INTERNAL)
                    .hasParent(trace.getSpan(1))
                    .hasStatus(StatusData.error())
                    .hasException(rejection)
                    .hasAttributesSatisfyingExactly(
                        equalTo(
                            stringKey("resilience4j.circuit_breaker.name"),
                            experimental(innerName)),
                        equalTo(
                            stringKey("resilience4j.circuit_breaker.state"), experimental("open")),
                        equalTo(
                            stringKey("resilience4j.circuit_breaker.outcome"),
                            experimental("rejected")))));
  }

  private static void assertCircuitBreakerSpan(String state, String outcome) {
    assertCircuitBreakerSpan(state, outcome, null);
  }

  private static void assertCircuitBreakerSpan(
      String state, String outcome, Throwable expectedException) {
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasKind(SpanKind.INTERNAL).hasNoParent(),
            span -> {
              span.hasName("CircuitBreaker test-circuit-breaker")
                  .hasKind(SpanKind.INTERNAL)
                  .hasParent(trace.getSpan(0))
                  .hasAttributesSatisfyingExactly(
                      equalTo(
                          stringKey("resilience4j.circuit_breaker.name"),
                          experimental("test-circuit-breaker")),
                      equalTo(stringKey("resilience4j.circuit_breaker.state"), experimental(state)),
                      equalTo(
                          stringKey("resilience4j.circuit_breaker.outcome"),
                          experimental(outcome)));
              if (expectedException != null) {
                span.hasStatus(StatusData.error()).hasException(expectedException);
              }
            }));
  }

  private static <T> T experimental(T value) {
    return EXPERIMENTAL_ATTRIBUTES ? value : null;
  }
}
