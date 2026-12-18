/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.vertx.redis.client.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;

import io.opentelemetry.instrumentation.api.incubator.semconv.db.internal.RedisServerTarget;
import org.junit.jupiter.api.Test;

class RedisConnectionManagerUtilTest {

  @Test
  void restoresNestedServerTargets() {
    RedisConnectionManager outerManager =
        mock(RedisConnectionManager.class, withSettings().withoutAnnotations());
    RedisConnectionManager innerManager =
        mock(RedisConnectionManager.class, withSettings().withoutAnnotations());
    RedisServerTarget outerTarget = RedisServerTarget.ofHostAndPort("outer", 6379);
    RedisServerTarget innerTarget = RedisServerTarget.ofHostAndPort("inner", 6380);
    RedisConnectionManagerUtil.setServerTarget(outerManager, outerTarget);
    RedisConnectionManagerUtil.setServerTarget(innerManager, innerTarget);

    RedisServerTarget beforeOuter =
        RedisConnectionManagerUtil.currentServerTarget()
            .set(RedisConnectionManagerUtil.getServerTarget(outerManager));
    try {
      RedisServerTarget beforeInner =
          RedisConnectionManagerUtil.currentServerTarget()
              .set(RedisConnectionManagerUtil.getServerTarget(innerManager));
      try {
        assertThat(RedisConnectionManagerUtil.currentServerTarget().get()).isSameAs(innerTarget);
      } finally {
        RedisConnectionManagerUtil.currentServerTarget().restore(beforeInner);
      }

      assertThat(RedisConnectionManagerUtil.currentServerTarget().get()).isSameAs(outerTarget);
    } finally {
      RedisConnectionManagerUtil.currentServerTarget().restore(beforeOuter);
    }

    assertThat(RedisConnectionManagerUtil.currentServerTarget().get()).isNull();
  }
}
