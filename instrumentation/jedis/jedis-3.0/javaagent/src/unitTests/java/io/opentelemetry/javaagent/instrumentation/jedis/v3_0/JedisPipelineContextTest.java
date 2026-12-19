/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jedis.v3_0;

import static java.util.Collections.emptyList;
import static org.assertj.core.api.Assertions.assertThat;
import static redis.clients.jedis.Protocol.Command.INFO;
import static redis.clients.jedis.Protocol.Command.PING;

import io.opentelemetry.javaagent.instrumentation.jedis.v3_0.JedisPipelineInstrumentation.QueueCommandAdvice;
import org.junit.jupiter.api.Test;
import redis.clients.jedis.Connection;
import redis.clients.jedis.Pipeline;
import redis.clients.jedis.PipelineBase;
import redis.clients.jedis.ShardedJedisPipeline;

class JedisPipelineContextTest {
  @Test
  void nestedShardedCommandDoesNotJoinOuterBatch() {
    Pipeline outer = new Pipeline();
    ShardedJedisPipeline nested = new ShardedJedisPipeline();
    JedisRequest outerRequest = JedisRequest.create(new Connection(), PING, emptyList());
    JedisRequest nestedRequest = JedisRequest.create(new Connection(), INFO, emptyList());
    PipelineBase previous = QueueCommandAdvice.onEnter(outer);
    try {
      PipelineBase beforeNested = QueueCommandAdvice.onEnter(nested);
      try {
        assertThat(JedisPipelineContext.capture(nestedRequest)).isFalse();
      } finally {
        QueueCommandAdvice.stopCollecting(beforeNested);
      }
      assertThat(JedisPipelineContext.capture(outerRequest)).isTrue();
    } finally {
      QueueCommandAdvice.stopCollecting(previous);
    }
    assertThat(JedisPipelineContext.getAndClearCapturedRequests(outer))
        .containsExactly(outerRequest);
    assertThat(JedisPipelineContext.getAndClearCapturedRequests(nested)).isEmpty();
    assertThat(JedisPipelineContext.capture(outerRequest)).isFalse();
  }

  @Test
  void nestedPipelineRestoresOuterCapture() {
    Pipeline outer = new Pipeline();
    Pipeline nested = new Pipeline();
    JedisRequest outerRequest = JedisRequest.create(new Connection(), PING, emptyList());
    JedisRequest nestedRequest = JedisRequest.create(new Connection(), INFO, emptyList());
    PipelineBase previous = QueueCommandAdvice.onEnter(outer);
    try {
      PipelineBase beforeNested = QueueCommandAdvice.onEnter(nested);
      try {
        assertThat(JedisPipelineContext.capture(nestedRequest)).isTrue();
      } finally {
        QueueCommandAdvice.stopCollecting(beforeNested);
      }
      assertThat(JedisPipelineContext.capture(outerRequest)).isTrue();
    } finally {
      QueueCommandAdvice.stopCollecting(previous);
    }
    assertThat(JedisPipelineContext.getAndClearCapturedRequests(outer))
        .containsExactly(outerRequest);
    assertThat(JedisPipelineContext.getAndClearCapturedRequests(nested))
        .containsExactly(nestedRequest);
    assertThat(JedisPipelineContext.capture(outerRequest)).isFalse();
  }
}
