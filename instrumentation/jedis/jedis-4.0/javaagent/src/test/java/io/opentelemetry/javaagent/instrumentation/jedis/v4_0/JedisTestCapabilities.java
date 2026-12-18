/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jedis.v4_0;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import redis.clients.jedis.CommandArguments;
import redis.clients.jedis.Connection;
import redis.clients.jedis.DefaultJedisClientConfig;
import redis.clients.jedis.JedisClientConfig;
import redis.clients.jedis.UnifiedJedis;
import redis.clients.jedis.exceptions.JedisConnectionException;
import redis.clients.jedis.providers.ConnectionProvider;

final class JedisTestCapabilities {
  static final int CLIENT_SETINFO_COMMANDS =
      hasMethod(JedisClientConfig.class, "getClientSetInfoConfig") ? 2 : 0;
  static final boolean SENDS_HELLO_BY_DEFAULT = negotiatesProtocolByDefault();
  // Older Jedis calls Connection.quit() when discarding failed or idle pooled connections.
  static final boolean SENDS_QUIT_ON_POOL_CLEANUP = hasMethod(Connection.class, "quit");

  static int constructorConnectionAttempts() {
    AtomicInteger attempts = new AtomicInteger();
    ConnectionProvider provider =
        new ConnectionProvider() {
          @Override
          public Connection getConnection() {
            attempts.incrementAndGet();
            throw new JedisConnectionException("No Redis connection in constructor probe");
          }

          @Override
          public Connection getConnection(CommandArguments args) {
            return getConnection();
          }

          @Override
          public void close() {}
        };
    try (UnifiedJedis ignored = new UnifiedJedis(provider, 1, Duration.ZERO)) {
      return attempts.get();
    }
  }

  private static boolean hasMethod(Class<?> type, String name) {
    try {
      type.getMethod(name);
      return true;
    } catch (NoSuchMethodException ignored) {
      return false;
    }
  }

  private static boolean negotiatesProtocolByDefault() {
    try {
      return (boolean)
          JedisClientConfig.class
              .getMethod("isAutoNegotiateProtocol")
              .invoke(DefaultJedisClientConfig.builder().build());
    } catch (NoSuchMethodException ignored) {
      return false;
    } catch (ReflectiveOperationException e) {
      throw new LinkageError("Could not read the default Jedis protocol negotiation setting", e);
    }
  }

  private JedisTestCapabilities() {}
}
