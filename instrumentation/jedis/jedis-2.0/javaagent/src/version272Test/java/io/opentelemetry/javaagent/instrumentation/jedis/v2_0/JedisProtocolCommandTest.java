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
import static io.opentelemetry.semconv.incubating.ServerIncubatingAttributes.SERVER_SERVICE_NAME;
import static java.nio.charset.StandardCharsets.UTF_8;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.net.InetSocketAddress;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.testcontainers.containers.GenericContainer;
import redis.clients.jedis.Connection;
import redis.clients.jedis.Protocol;
import redis.clients.jedis.ProtocolCommand;

class JedisProtocolCommandTest {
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
  @CsvSource({"false, false", "false, true", "true, false", "true, true"})
  void capturesEnumAndCustomCommands(boolean customCommand, boolean withArguments) {
    String host = redisServer.getHost();
    int port = redisServer.getMappedPort(6379);
    String operation = withArguments ? "SET" : "PING";
    ProtocolCommand command =
        customCommand ? () -> operation.getBytes(UTF_8) : Protocol.Command.valueOf(operation);
    InetSocketAddress peer;
    try (CommandConnection connection = new CommandConnection(host, port)) {
      if (withArguments) {
        connection.sendWithArguments(command, "key".getBytes(UTF_8), "value".getBytes(UTF_8));
      } else {
        connection.sendWithoutArguments(command);
      }
      assertThat(connection.getStatusCodeReply()).isEqualTo(withArguments ? "OK" : "PONG");
      peer = (InetSocketAddress) connection.getSocket().getRemoteSocketAddress();
    }

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName(operation + " " + host + ":" + port)
                .hasKind(SpanKind.CLIENT)
                .hasNoParent()
                .hasAttributesSatisfyingExactly(
                    equalTo(DB_SYSTEM_NAME, "redis"),
                    equalTo(DB_OPERATION_NAME, operation),
                    equalTo(DB_QUERY_TEXT, withArguments ? "SET key ?" : "PING"),
                    equalTo(SERVER_SERVICE_NAME, expectedMappedServiceName()),
                    equalTo(SERVER_ADDRESS, host),
                    equalTo(SERVER_PORT, port),
                    equalTo(NETWORK_PEER_ADDRESS, peer.getAddress().getHostAddress()),
                    equalTo(NETWORK_PEER_PORT, peer.getPort()))));
  }

  private static class CommandConnection extends Connection {
    private CommandConnection(String host, int port) {
      super(host, port);
    }

    private void sendWithoutArguments(ProtocolCommand command) {
      sendCommand(command);
    }

    private void sendWithArguments(ProtocolCommand command, byte[]... args) {
      sendCommand(command, args);
    }
  }
}
