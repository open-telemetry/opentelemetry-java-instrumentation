/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jedis.v3_0;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.mock;

import io.opentelemetry.javaagent.instrumentation.jedis.v3_0.JedisPipelineInstrumentation.QueueCommandAdvice;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import redis.clients.jedis.Pipeline;
import redis.clients.jedis.PipelineBase;

class JedisPipelineContextTest {
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void skippedNestedEntryPreservesOuterCapture(boolean exceptionalExit) {
    Pipeline outer = new Pipeline();
    PipelineBase skipped = mock(PipelineBase.class);
    JedisRequest request = mock(JedisRequest.class);
    PipelineBase previous = QueueCommandAdvice.onEnter(outer);
    try {
      runNestedCommand(skipped, request, exceptionalExit);
      assertThat(JedisPipelineContext.capture(request)).isTrue();
    } finally {
      QueueCommandAdvice.stopCollecting(outer, previous);
    }
    assertThat(JedisPipelineContext.getAndClearCapturedRequests(outer))
        .containsExactly(request, request);
    assertThat(JedisPipelineContext.getAndClearCapturedRequests(skipped)).isEmpty();
    assertThat(JedisPipelineContext.capture(request)).isFalse();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void nestedPipelineRestoresOuterCapture(boolean exceptionalExit) {
    Pipeline outer = new Pipeline();
    Pipeline nested = new Pipeline();
    JedisRequest outerRequest = mock(JedisRequest.class);
    JedisRequest nestedRequest = mock(JedisRequest.class);
    PipelineBase previous = QueueCommandAdvice.onEnter(outer);
    try {
      runNestedCommand(nested, nestedRequest, exceptionalExit);
      assertThat(JedisPipelineContext.capture(outerRequest)).isTrue();
    } finally {
      QueueCommandAdvice.stopCollecting(outer, previous);
    }
    assertThat(JedisPipelineContext.getAndClearCapturedRequests(outer)).containsExactly(outerRequest);
    assertThat(JedisPipelineContext.getAndClearCapturedRequests(nested))
        .containsExactly(nestedRequest);
    assertThat(JedisPipelineContext.capture(outerRequest)).isFalse();
  }

  private static void runNestedCommand(
      PipelineBase pipeline, JedisRequest request, boolean exceptionalExit) {
    Throwable error =
        catchThrowable(
            () -> {
              PipelineBase previous = QueueCommandAdvice.onEnter(pipeline);
              try {
                assertThat(JedisPipelineContext.capture(request)).isTrue();
                if (exceptionalExit) {
                  throw new IllegalStateException("nested");
                }
              } finally {
                QueueCommandAdvice.stopCollecting(pipeline, previous);
              }
            });
    if (exceptionalExit) {
      assertThat(error).isInstanceOf(IllegalStateException.class).hasMessage("nested");
    } else {
      assertThat(error).isNull();
    }
  }
}
