/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jedis.v3_0;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.satisfies;
import static io.opentelemetry.semconv.DbAttributes.DB_NAMESPACE;
import static io.opentelemetry.semconv.DbAttributes.DB_OPERATION_NAME;
import static io.opentelemetry.semconv.DbAttributes.DB_QUERY_TEXT;
import static io.opentelemetry.semconv.DbAttributes.DB_SYSTEM_NAME;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PEER_ADDRESS;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PEER_PORT;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static java.util.Arrays.asList;
import static java.util.Collections.singleton;
import static org.awaitility.Awaitility.await;

import io.opentelemetry.instrumentation.test.utils.PortUtils;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import org.assertj.core.api.AbstractLongAssert;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.testcontainers.containers.Container;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPoolConfig;
import redis.clients.jedis.JedisSentinelPool;

class JedisSentinel30ClientTest {

  private static final String MASTER_NAME = "mymaster";

  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @RegisterExtension
  private static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  private static GenericContainer<?> sentinelServer;
  private static int sentinelPort;
  private static String sentinelEndpoint;

  @BeforeAll
  static void setup() {
    int masterPort = PortUtils.findOpenPort();
    sentinelPort = PortUtils.findOpenPort();
    String sentinelConfig =
        "port "
            + sentinelPort
            + "\\nsentinel monitor "
            + MASTER_NAME
            + " 127.0.0.1 "
            + masterPort
            + " 1\\n";
    sentinelServer =
        new GenericContainer<>("redis:6.2.3-alpine")
            .withExposedPorts(masterPort, sentinelPort)
            .withCommand(
                "sh",
                "-c",
                "redis-server --port "
                    + masterPort
                    + " --daemonize yes && printf '"
                    + sentinelConfig
                    + "' > /tmp/sentinel.conf && exec redis-server /tmp/sentinel.conf --sentinel")
            .waitingFor(Wait.forListeningPorts(masterPort, sentinelPort));
    sentinelServer.setPortBindings(
        asList(masterPort + ":" + masterPort, sentinelPort + ":" + sentinelPort));
    sentinelServer.start();
    cleanup.deferAfterAll(sentinelServer::stop);
    sentinelEndpoint = sentinelServer.getHost() + ":" + sentinelPort;
  }

  @Test
  void discoveryAndCommandsUseConfiguredTarget() {
    JedisSentinelPool pool = new JedisSentinelPool(MASTER_NAME, singleton(sentinelEndpoint));
    Jedis jedis = pool.getResource();
    try {
      jedis.set("key", "value");
      waitForSentinelSubscription();
    } finally {
      jedis.close();
      pool.destroy();
      waitForSentinelListenerToStop();
    }

    await()
        .untilAsserted(() -> {
          assertThat(testing.spans())
              .filteredOn(span -> span.getName().startsWith("SET"))
              .anySatisfy(span ->
                  assertThat(span)
                      .hasAttributesSatisfyingExactly(
                          equalTo(SERVER_ADDRESS, sentinelEndpoint + "/" + MASTER_NAME),
                          equalTo(SERVER_PORT, null),
                          equalTo(NETWORK_PEER_ADDRESS, "127.0.0.1"),
                          satisfies(NETWORK_PEER_PORT, AbstractLongAssert::isNotNegative),
                          equalTo(DB_SYSTEM_NAME, "redis"),
                          equalTo(DB_NAMESPACE, "0"),
                          equalTo(DB_OPERATION_NAME, "SET"),
                          equalTo(DB_QUERY_TEXT, "SET key ?")));
          assertThat(testing.spans())
              .filteredOn(span -> span.getName().startsWith("SENTINEL"))
              .isNotEmpty()
              .allSatisfy(span ->
                  assertThat(span)
                      .hasAttributesSatisfying(
                          equalTo(SERVER_ADDRESS, sentinelEndpoint + "/" + MASTER_NAME),
                          equalTo(SERVER_PORT, null)));
          assertThat(testing.spans())
              .filteredOn(span -> span.getName().startsWith("SUBSCRIBE"))
              .isNotEmpty()
              .allSatisfy(span ->
                  assertThat(span)
                      .hasAttributesSatisfying(
                          equalTo(SERVER_ADDRESS, sentinelEndpoint + "/" + MASTER_NAME),
                          equalTo(SERVER_PORT, null)));
        });
  }

  @Test
  void eagerlyCreatedConnectionsUseConfiguredTarget() {
    JedisPoolConfig config = new JedisPoolConfig();
    config.setMinIdle(1);
    config.setTimeBetweenEvictionRunsMillis(10);
    JedisSentinelPool pool =
        new JedisSentinelPool(MASTER_NAME, singleton(sentinelEndpoint), config, 2000, null, 1);
    cleanup.deferCleanup(pool);
    waitForSentinelSubscription();
    await().untilAsserted(() -> assertThat(pool.getNumIdle()).isEqualTo(1));

    try (Jedis jedis = pool.getResource()) {
      jedis.set("eager-key", "value");
    }

    await()
        .untilAsserted(() -> {
          assertThat(testing.spans())
              .filteredOn(span -> span.getName().startsWith("SELECT"))
              .isNotEmpty()
              .allSatisfy(span ->
                  assertThat(span)
                      .hasAttributesSatisfyingExactly(
                          equalTo(SERVER_ADDRESS, sentinelEndpoint + "/" + MASTER_NAME),
                          equalTo(SERVER_PORT, null),
                          equalTo(NETWORK_PEER_ADDRESS, "127.0.0.1"),
                          satisfies(NETWORK_PEER_PORT, AbstractLongAssert::isNotNegative),
                          equalTo(DB_SYSTEM_NAME, "redis"),
                          equalTo(DB_NAMESPACE, "0"),
                          equalTo(DB_OPERATION_NAME, "SELECT"),
                          equalTo(DB_QUERY_TEXT, "SELECT 1")));
          assertThat(testing.spans())
              .filteredOn(span -> span.getName().startsWith("SET"))
              .singleElement()
              .satisfies(span ->
                  assertThat(span)
                      .hasAttributesSatisfyingExactly(
                          equalTo(SERVER_ADDRESS, sentinelEndpoint + "/" + MASTER_NAME),
                          equalTo(SERVER_PORT, null),
                          equalTo(NETWORK_PEER_ADDRESS, "127.0.0.1"),
                          satisfies(NETWORK_PEER_PORT, AbstractLongAssert::isNotNegative),
                          equalTo(DB_SYSTEM_NAME, "redis"),
                          equalTo(DB_NAMESPACE, "1"),
                          equalTo(DB_OPERATION_NAME, "SET"),
                          equalTo(DB_QUERY_TEXT, "SET eager-key ?")));
        });
  }

  private static void waitForSentinelSubscription() {
    await()
        .untilAsserted(() -> {
          Container.ExecResult result =
              sentinelServer.execInContainer(
                  "redis-cli", "-p", Integer.toString(sentinelPort), "--raw", "CLIENT", "LIST");
          assertThat(result.getExitCode()).isZero();
          assertThat(result.getStdout()).contains("cmd=subscribe");
        });
  }

  private static void waitForSentinelListenerToStop() {
    await()
        .untilAsserted(() ->
            assertThat(Thread.getAllStackTraces().keySet())
                .noneMatch(thread ->
                    thread.isAlive()
                        && thread.getName().startsWith("MasterListener-" + MASTER_NAME + "-")
                        && thread.getName().endsWith(":" + sentinelPort + "]")));
  }
}
