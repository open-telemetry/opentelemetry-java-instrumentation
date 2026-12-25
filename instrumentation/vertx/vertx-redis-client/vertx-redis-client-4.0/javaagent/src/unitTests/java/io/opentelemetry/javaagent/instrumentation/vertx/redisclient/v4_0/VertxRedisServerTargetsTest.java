/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.redisclient.v4_0;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import io.opentelemetry.instrumentation.api.incubator.semconv.db.internal.RedisServerTarget;
import io.vertx.redis.client.RedisClientType;
import io.vertx.redis.client.RedisOptions;
import io.vertx.redis.client.impl.RedisConnectionManagerUtil;
import io.vertx.redis.client.impl.RedisURI;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class VertxRedisServerTargetsTest {

  @Test
  void standalone() {
    RedisServerTarget target =
        VertxRedisServerTargets.of(new RedisOptions().setConnectionString("redis://host:6379"));

    assertThat(target.getAddress()).isEqualTo("host");
    assertThat(target.getPort()).isNull();
  }

  @Test
  void standaloneUsesTheEffectiveDefaultPort() {
    RedisServerTarget target =
        VertxRedisServerTargets.of(new RedisOptions().setConnectionString("redis://host"));

    assertThat(target.getAddress()).isEqualTo("host");
    assertThat(target.getPort()).isNull();
  }

  @Test
  void standaloneDropsCredentialsDatabaseAndQuery() {
    RedisServerTarget target =
        VertxRedisServerTargets.of(
            new RedisOptions()
                .setConnectionString("redis://user:secret@host:6379/2?client_name=app#fragment"));

    assertThat(target.getAddress()).isEqualTo("host");
    assertThat(target.getPort()).isNull();
  }

  @Test
  void standaloneIgnoresTheEndpointsItNeverConnectsTo() {
    RedisServerTarget target =
        VertxRedisServerTargets.of(
            new RedisOptions()
                .addConnectionString("redis://host1:6379")
                .addConnectionString("redis://host2:6380"));

    assertThat(target.getAddress()).isEqualTo("host1");
    assertThat(target.getPort()).isNull();
  }

  @Test
  void standaloneKeepsItsDefaultMasterNameOut() {
    RedisServerTarget target =
        VertxRedisServerTargets.of(
            new RedisOptions().setConnectionString("redis://host:6379").setMasterName("mymaster"));

    assertThat(target.getAddress()).isEqualTo("host");
    assertThat(target.getPort()).isNull();
  }

  @Test
  void standaloneKeepsNonDefaultPortSeparate() {
    RedisServerTarget target =
        VertxRedisServerTargets.of(new RedisOptions().setConnectionString("redis://host:6380"));

    assertThat(target.getAddress()).isEqualTo("host");
    assertThat(target.getPort()).isEqualTo(6380);
  }

  @Test
  void clusterEndpointPermutationsRenderIdentically() {
    RedisServerTarget first =
        VertxRedisServerTargets.of(
            new RedisOptions()
                .setType(RedisClientType.CLUSTER)
                .addConnectionString("redis://node2:7001")
                .addConnectionString("redis://node1:7000"));
    RedisServerTarget second =
        VertxRedisServerTargets.of(
            new RedisOptions()
                .setType(RedisClientType.CLUSTER)
                .addConnectionString("redis://node1:7000")
                .addConnectionString("redis://node2:7001"));

    assertThat(first.getAddress()).isEqualTo("node1:7000,node2:7001");
    assertThat(second.getAddress()).isEqualTo(first.getAddress());
    assertThat(first.getPort()).isNull();
  }

  @Test
  void clusterWithOneEndpointKeepsItsPort() {
    RedisServerTarget target =
        VertxRedisServerTargets.of(
            new RedisOptions()
                .setType(RedisClientType.CLUSTER)
                .addConnectionString("redis://node1:7000"));

    assertThat(target.getAddress()).isEqualTo("node1");
    assertThat(target.getPort()).isEqualTo(7000);
  }

  @ParameterizedTest
  @MethodSource("clusterEndpointCases")
  void clusterRendersEndpoints(
      String firstEndpoint, String secondEndpoint, String expectedAddress) {
    RedisServerTarget target =
        VertxRedisServerTargets.of(
            new RedisOptions()
                .setType(RedisClientType.CLUSTER)
                .addConnectionString(firstEndpoint)
                .addConnectionString(secondEndpoint));

    assertThat(target.getAddress()).isEqualTo(expectedAddress);
    assertThat(target.getPort()).isNull();
  }

  private static Stream<Arguments> clusterEndpointCases() {
    return Stream.of(
        argumentSet(
            "omits a shared default port", "redis://node2", "redis://node1:6379", "node1,node2"),
        argumentSet(
            "keeps shared non-default ports in the address",
            "redis://node2:7000",
            "redis://node1:7000",
            "node1:7000,node2:7000"),
        argumentSet(
            "includes the effective default port when ports differ",
            "redis://node1",
            "redis://node2:7001",
            "node1:6379,node2:7001"),
        argumentSet(
            "keeps duplicate effective endpoints",
            "redis://node1",
            "redis://node1:6379",
            "node1,node1"),
        argumentSet(
            "sorts IPv6 endpoints without double bracketing",
            "redis://[2001:db8::2]:7001",
            "redis://[2001:db8::1]:7000",
            "[2001:db8::1]:7000,[2001:db8::2]:7001"),
        argumentSet(
            "drops credentials and database from the address",
            "redis://user:secret@node1:7000/2",
            "redis://node2:7001",
            "node1:7000,node2:7001"));
  }

  @Test
  void clusterWithMultipleUnixSocketsIsUnrepresentable() {
    RedisServerTarget target =
        VertxRedisServerTargets.of(
            new RedisOptions()
                .setType(RedisClientType.CLUSTER)
                .addConnectionString("unix:///var/run/redis2.sock")
                .addConnectionString("unix:///var/run/redis1.sock"));

    assertThat(target).isNull();
  }

  @Test
  void clusterWithOneUnixSocketKeepsItsPath() {
    RedisServerTarget target =
        VertxRedisServerTargets.of(
            new RedisOptions()
                .setType(RedisClientType.CLUSTER)
                .addConnectionString("unix:///var/run/redis.sock"));

    assertThat(target.getAddress()).isEqualTo("/var/run/redis.sock");
    assertThat(target.getPort()).isNull();
  }

  @Test
  void replicationPreservesSeedOrder() {
    RedisServerTarget target =
        VertxRedisServerTargets.of(
            new RedisOptions()
                .setType(RedisClientType.REPLICATION)
                .addConnectionString("redis://replica2:7001")
                .addConnectionString("redis://replica1:7000"));

    assertThat(target.getAddress()).isEqualTo("replica2:7001,replica1:7000");
    assertThat(target.getPort()).isNull();
  }

  @Test
  void sentinelsAreScopedByTheirMaster() {
    RedisServerTarget first =
        VertxRedisServerTargets.of(
            new RedisOptions()
                .setType(RedisClientType.SENTINEL)
                .setMasterName("themaster")
                .addConnectionString("redis://sentinel2:26380")
                .addConnectionString("redis://sentinel1:26379"));
    RedisServerTarget second =
        VertxRedisServerTargets.of(
            new RedisOptions()
                .setType(RedisClientType.SENTINEL)
                .setMasterName("themaster")
                .addConnectionString("redis://sentinel1:26379")
                .addConnectionString("redis://sentinel2:26380"));

    assertThat(first.getAddress()).isEqualTo("sentinel1:26379,sentinel2:26380/themaster");
    assertThat(second.getAddress()).isEqualTo(first.getAddress());
    assertThat(first.getPort()).isNull();
  }

  @Test
  void sentinelPreservesDuplicateDiscoveryEndpoints() {
    RedisServerTarget target =
        VertxRedisServerTargets.of(
            new RedisOptions()
                .setType(RedisClientType.SENTINEL)
                .setMasterName("themaster")
                .addConnectionString("redis://sentinel:26379")
                .addConnectionString("redis://sentinel:26379"));

    assertThat(target.getAddress()).isEqualTo("sentinel:26379,sentinel:26379/themaster");
    assertThat(target.getPort()).isNull();
  }

  @Test
  void sentinelOmitsUnsafeMasterSuffix() {
    RedisServerTarget target =
        VertxRedisServerTargets.of(
            new RedisOptions()
                .setType(RedisClientType.SENTINEL)
                .setMasterName("tenant/master")
                .addConnectionString("redis://sentinel:26379"));

    assertThat(target.getAddress()).isEqualTo("sentinel:26379");
    assertThat(target.getPort()).isNull();
  }

  @Test
  void invalidClusterEndpointMakesTheTargetUnrepresentable() {
    RedisServerTarget target =
        VertxRedisServerTargets.of(
            new RedisOptions()
                .setType(RedisClientType.CLUSTER)
                .addConnectionString("redis://working-cluster-seed:7000")
                .addConnectionString("redis://"));

    assertThat(target).isNull();
  }

  @Test
  void sentinelUsesTheEffectiveDefaultPort() {
    RedisServerTarget target =
        VertxRedisServerTargets.of(
            new RedisOptions()
                .setType(RedisClientType.SENTINEL)
                .setMasterName("themaster")
                .addConnectionString("redis://sentinel"));

    assertThat(target.getAddress()).isEqualTo("sentinel:6379/themaster");
    assertThat(target.getPort()).isNull();
  }

  @Test
  void sentinelWithoutMasterKeepsTheSentinelEndpoints() {
    RedisServerTarget target =
        VertxRedisServerTargets.of(
            new RedisOptions()
                .setType(RedisClientType.SENTINEL)
                .setMasterName("  ")
                .addConnectionString("redis://sentinel1:26379")
                .addConnectionString("redis://sentinel2:26380"));

    assertThat(target.getAddress()).isEqualTo("sentinel1:26379,sentinel2:26380");
    assertThat(target.getPort()).isNull();
  }

  @Test
  void laterOptionChangesDoNotChangeTheTarget() {
    RedisOptions options =
        new RedisOptions()
            .setType(RedisClientType.CLUSTER)
            .addConnectionString("redis://node1:7000")
            .addConnectionString("redis://node2:7001");
    RedisServerTarget target = VertxRedisServerTargets.of(options);

    options
        .setType(RedisClientType.SENTINEL)
        .setMasterName("themaster")
        .setConnectionString("redis://other:6379");

    assertThat(target.getAddress()).isEqualTo("node1:7000,node2:7001");
    assertThat(target.getPort()).isNull();
  }

  @Test
  void nullTargetReplacesPreviousTarget() {
    RedisURI redisUri = new RedisURI("redis://host:6379");
    VertxRedisServerTargets.set(redisUri, RedisServerTarget.ofEndpoint("host:6379"));

    VertxRedisServerTargets.set(redisUri, null);

    RedisConnectionManagerUtil.CapturedTarget capturedTarget =
        RedisConnectionManagerUtil.getRedisUriTarget(redisUri);
    assertThat(capturedTarget).isNotNull();
    assertThat(capturedTarget.getTarget()).isNull();
  }

  @Test
  void noOptions() {
    assertThat(VertxRedisServerTargets.of(null)).isNull();
  }
}
