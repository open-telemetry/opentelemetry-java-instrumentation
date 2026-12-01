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
import io.opentelemetry.javaagent.instrumentation.reactornetty.v1_0.ResponseReceiverInstrumentation.ResponseMonoAdvice;
import org.junit.jupiter.api.Test;
import reactor.netty.http.client.HttpClient;

class ResponseReceiverInstrumentationTest {

  @Test
  void restoresCallDepthWhenInstrumentingThrows() {
    HttpClient client =
        mock(HttpClient.class, withSettings().extraInterfaces(HttpClient.ResponseReceiver.class));
    RuntimeException failure = new RuntimeException("failure");
    when(client.configuration()).thenThrow(failure);
    CallDepth callDepth = CallDepth.forClass(HttpClient.ResponseReceiver.class);

    assertThatThrownBy(() -> ResponseMonoAdvice.onEnter((HttpClient.ResponseReceiver<?>) client))
        .isSameAs(failure);
    assertThat(ResponseMonoAdvice.onExit(null)).isNull();

    assertThat(callDepth.getAndIncrement()).isZero();
    assertThat(callDepth.decrementAndGet()).isZero();
  }

  @Test
  void replacementRunsAtNestedDepthAndRestoresDepthOnFailure() {
    CallDepth callDepth = CallDepth.forClass(HttpClient.ResponseReceiver.class);
    AdviceScope outer = ResponseMonoAdvice.onEnter(HttpClient.create().get());
    RuntimeException failure = new RuntimeException("failure");

    assertThatThrownBy(() ->
            AdviceScope.end(
                outer,
                receiver -> {
                  AdviceScope nested = ResponseMonoAdvice.onEnter(receiver);
                  assertThat(nested).isNotInstanceOf(Runnable.class);
                  assertThat(ResponseMonoAdvice.onExit(nested)).isNull();
                  assertThat(callDepth.getAndIncrement()).isEqualTo(1);
                  assertThat(callDepth.decrementAndGet()).isEqualTo(1);
                  throw failure;
                }))
        .isSameAs(failure);

    assertThat(callDepth.getAndIncrement()).isZero();
    assertThat(callDepth.decrementAndGet()).isZero();
  }
}
