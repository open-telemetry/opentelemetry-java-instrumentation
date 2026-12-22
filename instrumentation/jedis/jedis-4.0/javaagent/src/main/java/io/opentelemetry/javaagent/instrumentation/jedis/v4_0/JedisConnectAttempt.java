/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jedis.v4_0;

import static java.util.logging.Level.FINE;

import io.opentelemetry.instrumentation.api.incubator.semconv.db.internal.RedisServerTarget;
import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;
import java.util.logging.Logger;
import javax.annotation.Nullable;
import redis.clients.jedis.Connection;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.JedisSocketFactory;

public final class JedisConnectAttempt {
  private static final Logger logger = Logger.getLogger(JedisConnectAttempt.class.getName());
  private static final ScopedThreadValue<JedisConnectAttempt> currentAttempt =
      new ScopedThreadValue<>();

  private final Connection connection;
  private final JedisSocketFactory socketFactory;
  @Nullable private final JedisConnectAttempt previous;
  @Nullable private RedisServerTarget selectedTarget;
  private boolean targetSelected;

  JedisConnectAttempt(Connection connection, JedisSocketFactory socketFactory) {
    this.connection = connection;
    this.socketFactory = socketFactory;
    previous = currentAttempt.set(this);
  }

  public static void capture(HostAndPort selected, JedisSocketFactory socketFactory) {
    try {
      JedisConnectAttempt attempt = currentAttempt.get();
      if (attempt != null && attempt.socketFactory == socketFactory && !attempt.targetSelected) {
        attempt.selectedTarget =
            JedisConfiguredTargets.selectedSocketFactoryTarget(socketFactory, selected);
        attempt.targetSelected = true;
        JedisConnectionInstrumentation.PendingSend.start(
            attempt.connection, attempt.selectedTarget);
      }
    } catch (Throwable t) {
      logger.log(FINE, "Failed to capture selected Jedis target", t);
    }
  }

  void close(@Nullable Throwable failure) {
    currentAttempt.restore(previous);
    if (failure == null && targetSelected && connection.isConnected()) {
      JedisSingletons.refreshServerTarget(connection, selectedTarget);
    }
  }
}
