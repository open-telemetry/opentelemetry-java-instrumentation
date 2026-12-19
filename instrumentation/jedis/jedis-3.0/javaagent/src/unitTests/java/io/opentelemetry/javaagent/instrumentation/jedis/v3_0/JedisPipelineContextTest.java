/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jedis.v3_0;

import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;
import static org.assertj.core.api.Assertions.assertThat;
import static redis.clients.jedis.Protocol.Command.INFO;
import static redis.clients.jedis.Protocol.Command.PING;

import io.opentelemetry.javaagent.instrumentation.jedis.v3_0.JedisPipelineInstrumentation.QueueCommandAdvice;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import redis.clients.jedis.Connection;
import redis.clients.jedis.Pipeline;
import redis.clients.jedis.PipelineBase;
import redis.clients.jedis.ShardedJedisPipeline;

class JedisPipelineContextTest {
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void nestedPipelineRestoresOuterCapture(boolean sharded) {
    Pipeline outer = new Pipeline();
    PipelineBase nested = sharded ? new ShardedJedisPipeline() : new Pipeline();
    JedisRequest outerRequest = JedisRequest.create(new Connection(), PING, emptyList());
    JedisRequest nestedRequest = JedisRequest.create(new Connection(), INFO, emptyList());
    PipelineBase previous = QueueCommandAdvice.onEnter(outer);
    try {
      PipelineBase beforeNested = QueueCommandAdvice.onEnter(nested);
      try {
        assertThat(JedisPipelineContext.capture(nestedRequest)).isEqualTo(!sharded);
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
        .containsExactlyElementsOf(sharded ? emptyList() : singletonList(nestedRequest));
    assertThat(JedisPipelineContext.capture(outerRequest)).isFalse();
  }
}
