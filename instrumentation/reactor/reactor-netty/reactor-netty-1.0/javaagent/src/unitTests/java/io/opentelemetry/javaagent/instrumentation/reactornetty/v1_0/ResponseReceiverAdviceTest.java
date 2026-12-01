/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.reactornetty.v1_0;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import io.opentelemetry.javaagent.bootstrap.CallDepth;
import io.opentelemetry.javaagent.instrumentation.reactornetty.v1_0.ResponseReceiverInstrumentation.AdviceScope;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;

class ResponseReceiverAdviceTest {

  @ParameterizedTest
  @MethodSource("exitAdvice")
  void balancesNestedFailureWithoutDecoratingResult(Function<AdviceScope, ?> exit) {
    CallDepth callDepth = CallDepth.forClass(ResponseReceiverAdviceTest.class);
    callDepth.getAndIncrement();
    HttpClient.ResponseReceiver<?> receiver = mock(HttpClient.ResponseReceiver.class);
    AdviceScope scope = AdviceScope.start(callDepth, receiver);

    assertThat(exit.apply(scope)).isNull();

    assertThat(callDepth.decrementAndGet()).isZero();
    verifyNoInteractions(receiver);
  }

  private static Stream<Function<AdviceScope, ?>> exitAdvice() {
    return Stream.of(
        scope -> ResponseReceiverInstrumentation.ResponseMonoAdvice.onExit(null, scope),
        scope ->
            ResponseReceiverInstrumentation.ResponseFluxAdvice.onExit(
                (response, content) -> Flux.empty(), null, scope),
        scope ->
            ResponseReceiverInstrumentation.ResponseConnectionAdvice.onExit(
                (response, connection) -> Flux.empty(), null, scope),
        scope -> ResponseReceiverInstrumentation.ResponseContentAdvice.onExit(null, scope),
        scope ->
            ResponseReceiverInstrumentation.ResponseSingleAdvice.onExit(
                (response, content) -> Mono.empty(), null, scope));
  }

  @Test
  void decoratesSuccessfulResultBeforeReleasingDepth() {
    CallDepth callDepth = CallDepth.forClass(ResponseReceiverAdviceTest.class);
    AdviceScope scope = AdviceScope.start(callDepth, HttpClient.create().get());

    assertThat(
            scope.end(
                "original",
                receiver -> {
                  int depth = callDepth.getAndIncrement();
                  callDepth.decrementAndGet();
                  assertThat(depth).isEqualTo(1);
                  return "decorated";
                }))
        .isEqualTo("decorated");

    assertDepthIsZero(callDepth);
  }

  @Test
  void balancesDepthWhenDecorationFails() {
    CallDepth callDepth = CallDepth.forClass(ResponseReceiverAdviceTest.class);
    AdviceScope scope = AdviceScope.start(callDepth, HttpClient.create().get());
    IllegalStateException failure = new IllegalStateException("decoration failed");

    assertThatThrownBy(
            () ->
                scope.end(
                    null,
                    receiver -> {
                      throw failure;
                    }))
        .isSameAs(failure);

    assertDepthIsZero(callDepth);
  }

  private static void assertDepthIsZero(CallDepth callDepth) {
    int depth = callDepth.getAndIncrement();
    callDepth.decrementAndGet();
    assertThat(depth).isZero();
  }
}
