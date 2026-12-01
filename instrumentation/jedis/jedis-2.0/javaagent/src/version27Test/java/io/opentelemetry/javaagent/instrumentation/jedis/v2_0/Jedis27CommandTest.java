/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jedis.v2_0;

import static io.opentelemetry.instrumentation.testing.util.TestServerServiceMapping.expectedMappedServiceName;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.DbAttributes.DB_OPERATION_NAME;
import static io.opentelemetry.semconv.DbAttributes.DB_QUERY_TEXT;
import static io.opentelemetry.semconv.DbAttributes.DB_SYSTEM_NAME;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PEER_ADDRESS;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PEER_PORT;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemNameIncubatingValues.REDIS;
import static io.opentelemetry.semconv.incubating.ServerIncubatingAttributes.SERVER_SERVICE_NAME;
import static java.nio.charset.StandardCharsets.UTF_8;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.net.InetSocketAddress;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.testcontainers.containers.GenericContainer;
import redis.clients.jedis.Connection;
import redis.clients.jedis.Protocol;
import redis.clients.jedis.ProtocolCommand;

@SuppressWarnings("deprecation") // using deprecated semconv
class Jedis27CommandTest {
  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @RegisterExtension
  private static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  private static final GenericContainer<?> redisServer =
      new GenericContainer<>("redis:6.2.3-alpine").withExposedPorts(6379);

  @BeforeAll
  static void setup() {
    redisServer.start();
    cleanup.deferAfterAll(redisServer::stop);
  }

  @ParameterizedTest
  @MethodSource("commands")
  void customCommand(ProtocolCommand command) {
    TestConnection connection = newConnection();
    connection.send(command, "hello".getBytes(UTF_8));
    assertThat(connection.getBulkReply()).isEqualTo("hello");

    assertPing(connection, "PING hello");
  }

  private static Stream<ProtocolCommand> commands() {
    return Stream.of(
        Protocol.Command.PING, () -> "PING".getBytes(UTF_8), CustomCommand.CUSTOM_PING);
  }

  @Test
  void commandWithoutArguments() {
    TestConnection connection = newConnection();
    connection.sendPing();
    assertThat(connection.getStatusCodeReply()).isEqualTo("PONG");

    assertPing(connection, "PING");
  }

  private static TestConnection newConnection() {
    TestConnection connection =
        new TestConnection(redisServer.getHost(), redisServer.getMappedPort(6379));
    cleanup.deferCleanup(connection::disconnect);
    return connection;
  }

  private static void assertPing(Connection connection, String queryText) {
    InetSocketAddress peer = (InetSocketAddress) connection.getSocket().getRemoteSocketAddress();
    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(
                span ->
                    span.hasName("PING " + connection.getHost() + ":" + connection.getPort())
                        .hasKind(SpanKind.CLIENT)
                        .hasNoParent()
                        .hasAttributesSatisfyingExactly(
                            equalTo(DB_SYSTEM_NAME, REDIS),
                            equalTo(DB_OPERATION_NAME, "PING"),
                            equalTo(DB_QUERY_TEXT, queryText),
                            equalTo(SERVER_ADDRESS, connection.getHost()),
                            equalTo(SERVER_PORT, connection.getPort()),
                            equalTo(NETWORK_PEER_ADDRESS, peer.getAddress().getHostAddress()),
                            equalTo(NETWORK_PEER_PORT, peer.getPort()),
                            equalTo(SERVER_SERVICE_NAME, expectedMappedServiceName()))));
  }

  private enum CustomCommand implements ProtocolCommand {
    CUSTOM_PING;

    @Override
    public byte[] getRaw() {
      return "PING".getBytes(UTF_8);
    }
  }

  private static class TestConnection extends Connection {
    TestConnection(String host, int port) {
      super(host, port);
    }

    void send(ProtocolCommand command, byte[] argument) {
      sendCommand(command, argument);
    }

    void sendPing() {
      sendCommand(Protocol.Command.PING);
    }
  }
}
