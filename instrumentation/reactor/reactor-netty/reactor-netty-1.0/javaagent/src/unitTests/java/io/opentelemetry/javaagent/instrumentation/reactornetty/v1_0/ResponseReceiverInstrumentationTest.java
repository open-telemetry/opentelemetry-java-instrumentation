/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.reactornetty.v1_0;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import io.opentelemetry.javaagent.bootstrap.CallDepth;
import io.opentelemetry.javaagent.instrumentation.reactornetty.v1_0.ResponseReceiverInstrumentation.AdviceScope;
import java.util.function.BiFunction;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import reactor.netty.http.client.HttpClient;

class ResponseReceiverInstrumentationTest {

  @Test
  void restoresCallDepthWhenInstrumentingThrows() {
    HttpClient client =
        mock(HttpClient.class, withSettings().extraInterfaces(HttpClient.ResponseReceiver.class));
    RuntimeException failure = new RuntimeException("failure");
    when(client.configuration()).thenThrow(failure);
    CallDepth callDepth = CallDepth.forClass(HttpClient.ResponseReceiver.class);

    assertThatThrownBy(() -> AdviceScope.start(callDepth, (HttpClient.ResponseReceiver<?>) client))
        .isSameAs(failure);

    assertThat(callDepth.getAndIncrement()).isZero();
    assertThat(callDepth.decrementAndGet()).isZero();
  }

  @ParameterizedTest
  @MethodSource("exitAdvices")
  void nestedFailureRestoresCallDepth(BiFunction<AdviceScope, Throwable, Object> exitAdvice)
      throws Throwable {
    HttpClient.ResponseReceiver<?> receiver = HttpClient.create().get();
    CallDepth callDepth = CallDepth.forClass(HttpClient.ResponseReceiver.class);
    AdviceScope outer = AdviceScope.start(callDepth, receiver);
    try {
      AdviceScope nested = AdviceScope.start(callDepth, receiver);
      assertThat(exitAdvice.apply(nested, new IllegalStateException("failure"))).isNull();
      assertThat(callDepth.getAndIncrement()).isEqualTo(1);
      assertThat(callDepth.decrementAndGet()).isEqualTo(1);
    } finally {
      outer.end(null, null, modified -> null);
    }
    assertThat(callDepth.getAndIncrement()).isZero();
    assertThat(callDepth.decrementAndGet()).isZero();
  }

  @ParameterizedTest
  @MethodSource("exitAdvices")
  void suppressedEntryHasNoExitWork(BiFunction<AdviceScope, Throwable, Object> exitAdvice) {
    assertThat(exitAdvice.apply(null, null)).isNull();
    assertThat(exitAdvice.apply(null, new IllegalStateException("failure"))).isNull();
  }

  private static Stream<BiFunction<AdviceScope, Throwable, Object>> exitAdvices() {
    return Stream.of(
        (scope, throwable) ->
            ResponseReceiverInstrumentation.ResponseMonoAdvice.onExit(null, scope, throwable),
        (scope, throwable) ->
            ResponseReceiverInstrumentation.ResponseFluxAdvice.onExit(null, null, scope, throwable),
        (scope, throwable) ->
            ResponseReceiverInstrumentation.ResponseConnectionAdvice.onExit(
                null, null, scope, throwable),
        (scope, throwable) ->
            ResponseReceiverInstrumentation.ResponseContentAdvice.onExit(null, scope, throwable),
        (scope, throwable) ->
            ResponseReceiverInstrumentation.ResponseSingleAdvice.onExit(
                null, null, scope, throwable));
  }

  @Test
  void failedResponseDoesNotInvokeReplacement() throws Throwable {
    CallDepth callDepth = CallDepth.forClass(HttpClient.ResponseReceiver.class);
    AdviceScope scope = AdviceScope.start(callDepth, HttpClient.create().get());

    Object result =
        scope.end(
            null,
            new IllegalStateException("failure"),
            receiver -> {
              throw new AssertionError("Must not invoke replacement on failure");
            });
    assertThat(result).isNull();

    assertThat(callDepth.getAndIncrement()).isZero();
    assertThat(callDepth.decrementAndGet()).isZero();
  }

  @Test
  void replacementFailureRestoresCallDepth() throws Throwable {
    CallDepth callDepth = CallDepth.forClass(HttpClient.ResponseReceiver.class);
    AdviceScope scope = AdviceScope.start(callDepth, HttpClient.create().get());
    RuntimeException failure = new RuntimeException("failure");

    assertThatThrownBy(
            () ->
                scope.end(
                    null,
                    null,
                    receiver -> {
                      throw failure;
                    }))
        .isSameAs(failure);

    assertThat(callDepth.getAndIncrement()).isZero();
    assertThat(callDepth.decrementAndGet()).isZero();
  }
}
