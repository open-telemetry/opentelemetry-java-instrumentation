/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jedis.v4_0;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.internal.RedisServerTarget;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import java.util.Collection;
import java.util.Objects;
import javax.annotation.Nullable;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.JedisClusterInfoCache;
import redis.clients.jedis.JedisSocketFactory;
import redis.clients.jedis.providers.ConnectionProvider;
import redis.clients.jedis.util.Pool;

public class JedisConfiguredTargets {
  private static final VirtualField<JedisSocketFactory, SocketFactoryTarget>
      SOCKET_FACTORY_CONFIGURED_TARGET =
          VirtualField.find(JedisSocketFactory.class, SocketFactoryTarget.class);

  private static final VirtualField<Pool<?>, ConfiguredTarget> SENTINEL_POOL_CONFIGURED_TARGET =
      VirtualField.find(Pool.class, ConfiguredTarget.class);

  private static final VirtualField<ConnectionProvider, ConfiguredTarget>
      PROVIDER_CONFIGURED_TARGET =
          VirtualField.find(ConnectionProvider.class, ConfiguredTarget.class);

  private static final VirtualField<JedisClusterInfoCache, ConfiguredTarget>
      TOPOLOGY_CONFIGURED_TARGET =
          VirtualField.find(JedisClusterInfoCache.class, ConfiguredTarget.class);

  private static final ContextKey<ConfiguredTarget> CURRENT_CONFIGURED_TARGET =
      ContextKey.named("opentelemetry-jedis-configured-target");

  public static void setSocketFactoryTarget(
      JedisSocketFactory socketFactory, HostAndPort hostAndPort) {
    String host = hostAndPort.getHost();
    int port = hostAndPort.getPort();
    SOCKET_FACTORY_CONFIGURED_TARGET.set(
        socketFactory, new SocketFactoryTarget(host, port, currentOrDirectTarget(host, port)));
  }

  @Nullable
  static RedisServerTarget socketFactoryTarget(@Nullable JedisSocketFactory socketFactory) {
    SocketFactoryTarget configuredTarget =
        socketFactory == null ? null : SOCKET_FACTORY_CONFIGURED_TARGET.get(socketFactory);
    return configuredTarget == null ? null : configuredTarget.target;
  }

  @Nullable
  static RedisServerTarget selectedSocketFactoryTarget(
      JedisSocketFactory socketFactory, HostAndPort selected) {
    String host = selected.getHost();
    int port = selected.getPort();
    SocketFactoryTarget configuredTarget = SOCKET_FACTORY_CONFIGURED_TARGET.get(socketFactory);
    if (configuredTarget != null
        && configuredTarget.port == port
        && Objects.equals(configuredTarget.host, host)) {
      return configuredTarget.target;
    }
    return RedisServerTarget.ofHostAndPort(host, port);
  }

  public static void setSentinelPoolTarget(Pool<?> pool, @Nullable RedisServerTarget target) {
    SENTINEL_POOL_CONFIGURED_TARGET.set(pool, ConfiguredTarget.create(target));
  }

  public static void setProviderTarget(
      ConnectionProvider provider, @Nullable RedisServerTarget target) {
    PROVIDER_CONFIGURED_TARGET.set(provider, ConfiguredTarget.create(target));
  }

  public static void setTopologyTarget(
      @Nullable JedisClusterInfoCache topologyOwner, @Nullable RedisServerTarget target) {
    if (topologyOwner == null) {
      return;
    }
    TOPOLOGY_CONFIGURED_TARGET.set(topologyOwner, ConfiguredTarget.create(target));
  }

  public static void setTopologyTargetFromNodes(
      JedisClusterInfoCache topologyOwner, Collection<?> startNodes) {
    setTopologyTarget(topologyOwner, JedisServerTarget.ofNodes(startNodes));
  }

  @Nullable
  public static Context providerTargetContext(ConnectionProvider provider) {
    ConfiguredTarget configuredTarget = getProviderTarget(provider);
    return configuredTarget != null ? configuredTargetContext(configuredTarget) : null;
  }

  @Nullable
  public static Context topologyTargetContext(JedisClusterInfoCache topologyOwner) {
    ConfiguredTarget configuredTarget = TOPOLOGY_CONFIGURED_TARGET.get(topologyOwner);
    return configuredTarget != null ? configuredTargetContext(configuredTarget) : null;
  }

  @Nullable
  public static Context sentinelPoolTargetContext(Pool<?> pool) {
    ConfiguredTarget configuredTarget = SENTINEL_POOL_CONFIGURED_TARGET.get(pool);
    return configuredTarget != null ? configuredTargetContext(configuredTarget) : null;
  }

  public static Context configuredTargetContext(@Nullable RedisServerTarget target) {
    return configuredTargetContext(ConfiguredTarget.create(target));
  }

  private static Context configuredTargetContext(ConfiguredTarget configuredTarget) {
    return Context.current().with(CURRENT_CONFIGURED_TARGET, configuredTarget);
  }

  @Nullable
  private static ConfiguredTarget getProviderTarget(ConnectionProvider provider) {
    return PROVIDER_CONFIGURED_TARGET.get(provider);
  }

  @Nullable
  private static RedisServerTarget currentOrDirectTarget(@Nullable String host, int port) {
    ConfiguredTarget configuredTarget = Context.current().get(CURRENT_CONFIGURED_TARGET);
    if (configuredTarget != null) {
      return configuredTarget.target;
    }
    return RedisServerTarget.ofHostAndPort(host, port);
  }

  private JedisConfiguredTargets() {}

  static final class SocketFactoryTarget {
    @Nullable private final String host;
    private final int port;
    @Nullable private final RedisServerTarget target;

    private SocketFactoryTarget(
        @Nullable String host, int port, @Nullable RedisServerTarget target) {
      this.host = host;
      this.port = port;
      this.target = target;
    }
  }

  static final class ConfiguredTarget {
    private static final ConfiguredTarget UNREPRESENTABLE = new ConfiguredTarget(null);

    @Nullable private final RedisServerTarget target;

    private static ConfiguredTarget create(@Nullable RedisServerTarget target) {
      return target == null ? UNREPRESENTABLE : new ConfiguredTarget(target);
    }

    private ConfiguredTarget(@Nullable RedisServerTarget target) {
      this.target = target;
    }
  }
}
