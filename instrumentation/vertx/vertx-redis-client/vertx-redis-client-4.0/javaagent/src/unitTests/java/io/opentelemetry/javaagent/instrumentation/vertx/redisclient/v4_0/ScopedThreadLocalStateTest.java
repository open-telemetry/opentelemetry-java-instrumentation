/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.redisclient.v4_0;

import static io.opentelemetry.javaagent.instrumentation.vertx.redisclient.v4_0.VertxRedisClientSingletons.currentRedisUri;
import static org.assertj.core.api.Assertions.assertThat;

import io.vertx.redis.client.impl.RedisURI;
import org.junit.jupiter.api.Test;

class ScopedThreadLocalStateTest {

  @Test
  void restoresNestedRedisUris() {
    RedisURI outer = new RedisURI("redis://outer:6379");
    RedisURI inner = new RedisURI("redis://inner:6380");

    RedisURI beforeOuter = currentRedisUri().set(outer);
    try {
      RedisURI beforeInner = currentRedisUri().set(inner);
      try {
        assertThat(currentRedisUri().get()).isSameAs(inner);
      } finally {
        currentRedisUri().restore(beforeInner);
      }

      assertThat(currentRedisUri().get()).isSameAs(outer);
    } finally {
      currentRedisUri().restore(beforeOuter);
    }

    assertThat(currentRedisUri().get()).isNull();
  }
}
