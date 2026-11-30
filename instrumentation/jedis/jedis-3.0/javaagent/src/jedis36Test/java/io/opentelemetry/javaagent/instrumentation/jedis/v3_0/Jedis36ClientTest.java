/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jedis.v3_0;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.instrumentation.testing.util.TestServerServiceMapping.expectedMappedServiceName;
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
import static java.util.Collections.singletonList;

import io.opentelemetry.instrumentation.test.utils.PortUtils;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import org.apache.commons.pool2.impl.GenericObjectPoolConfig;
import org.assertj.core.api.AbstractLongAssert;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.testcontainers.containers.GenericContainer;
import redis.clients.jedis.DefaultJedisClientConfig;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

class Jedis36ClientTest {

  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @RegisterExtension
  private static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  private static GenericContainer<?> redisServer;
  private static int port;

  @BeforeAll
  static void setup() {
    port = PortUtils.findOpenPort();
    redisServer = new GenericContainer<>("redis:6.2.3-alpine").withExposedPorts(6379);
    redisServer.setPortBindings(singletonList(port + ":6379"));
    redisServer.start();
    cleanup.deferAfterAll(redisServer::stop);
  }

  @Test
  void pooledHostAndPortCommandUsesOriginalTarget() {
    HostAndPort endpoint = HostAndPort.parseString("localhost:" + port);
    JedisPool pool =
        new JedisPool(
            new GenericObjectPoolConfig<Jedis>(),
            endpoint,
            DefaultJedisClientConfig.builder().build());
    cleanup.deferCleanup(pool);

    try (Jedis pooled = pool.getResource()) {
      pooled.set("pooled-host-and-port", "value");
    }

    testing.waitForTraces(1);
    assertThat(testing.spans())
        .singleElement()
        .satisfies(span ->
            assertThat(span)
                .hasAttributesSatisfyingExactly(
                    equalTo(SERVER_ADDRESS, "localhost"),
                    equalTo(SERVER_PORT, port),
                    equalTo(DB_SYSTEM_NAME, "redis"),
                    equalTo(DB_QUERY_TEXT, "SET pooled-host-and-port ?"),
                    equalTo(DB_OPERATION_NAME, "SET"),
                    equalTo(DB_NAMESPACE, "0"),
                    equalTo(stringKey("server.service.name"), expectedMappedServiceName()),
                    satisfies(NETWORK_PEER_ADDRESS, val -> val.isNotBlank()),
                    satisfies(NETWORK_PEER_PORT, AbstractLongAssert::isNotNegative)));
  }
}
