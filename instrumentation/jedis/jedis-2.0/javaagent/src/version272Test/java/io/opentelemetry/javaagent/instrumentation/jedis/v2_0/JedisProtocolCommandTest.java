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
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import redis.clients.jedis.Connection;
import redis.clients.jedis.Protocol;
import redis.clients.jedis.ProtocolCommand;

/**
 * In Jedis 2.x, 2.7.1 accepts ProtocolCommand on the byte[]... sendCommand overload only, 2.7.2
 * accepts it on both the no-argument and byte[]... overloads, and 2.7.3 and later use enum
 * signatures again. This test is pinned to 2.7.2 to exercise both instrumented overloads with
 * Protocol.Command enum values and custom commands, which cannot be cast to the enum.
 *
 * <p>The installed agent traces enum commands with their name and sanitized query, and skips custom
 * commands without affecting their replies.
 */
class JedisProtocolCommandTest {
  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @ParameterizedTest
  @CsvSource({"PING, false", "PING, true", "SET, false", "SET, true"})
  void tracesOnlyEnumCommands(String operation, boolean customCommand) throws IOException {
    String host = "127.0.0.1";
    boolean withArguments = operation.equals("SET");
    String reply = withArguments ? "OK" : "PONG";
    ProtocolCommand command =
        customCommand ? () -> operation.getBytes(UTF_8) : Protocol.Command.valueOf(operation);
    int port;
    try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName(host));
        CommandConnection connection = new CommandConnection(host, server.getLocalPort())) {
      port = server.getLocalPort();
      server.setSoTimeout(10_000);
      if (withArguments) {
        connection.sendWithArguments(command, "key".getBytes(UTF_8), "value".getBytes(UTF_8));
      } else {
        connection.sendWithoutArguments(command);
      }
      try (Socket peer = server.accept()) {
        peer.getOutputStream().write(("+" + reply + "\r\n").getBytes(UTF_8));
        assertThat(connection.getStatusCodeReply()).isEqualTo(reply);
      }
    }

    if (customCommand) {
      assertThat(testing.spans()).isEmpty();
      return;
    }

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName(operation + " " + host + ":" + port)
                .hasKind(SpanKind.CLIENT)
                .hasNoParent()
                .hasAttributesSatisfyingExactly(
                    equalTo(DB_SYSTEM_NAME, REDIS),
                    equalTo(DB_OPERATION_NAME, operation),
                    equalTo(DB_QUERY_TEXT, withArguments ? "SET key ?" : "PING"),
                    equalTo(SERVER_SERVICE_NAME, expectedMappedServiceName()),
                    equalTo(SERVER_ADDRESS, host),
                    equalTo(SERVER_PORT, port),
                    equalTo(NETWORK_PEER_ADDRESS, host),
                    equalTo(NETWORK_PEER_PORT, port))));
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
