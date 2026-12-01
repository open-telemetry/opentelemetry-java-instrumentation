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
import static java.nio.charset.StandardCharsets.US_ASCII;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.SpanDataAssert;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.stream.Stream;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import redis.clients.jedis.Connection;
import redis.clients.jedis.Protocol;
import redis.clients.jedis.ProtocolCommand;

@SuppressWarnings("deprecation") // using deprecated semconv
class Jedis27CommandTest {
  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @ParameterizedTest
  @MethodSource("commands")
  void instrumentsBothCommandOverloads(ProtocolCommand command) throws IOException {
    try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        TestConnection connection =
            new TestConnection(server.getInetAddress().getHostAddress(), server.getLocalPort())) {
      server.setSoTimeout(10_000);
      connection.send(command);
      try (Socket peer = server.accept()) {
        peer.getOutputStream().write("+PONG\r\n$5\r\nhello\r\n".getBytes(US_ASCII));
        assertThat(connection.getStatusCodeReply()).isEqualTo("PONG");
        connection.send(command, "hello".getBytes(US_ASCII));
        assertThat(connection.getBulkReply()).isEqualTo("hello");
      }

      testing.waitAndAssertTraces(
          trace -> trace.hasSpansSatisfyingExactly(span -> assertPing(span, connection, "PING")),
          trace ->
              trace.hasSpansSatisfyingExactly(span -> assertPing(span, connection, "PING hello")));
    }
  }

  private static Stream<ProtocolCommand> commands() {
    return Stream.of(Protocol.Command.PING, CustomCommand.CUSTOM_PING);
  }

  private static void assertPing(SpanDataAssert span, Connection connection, String queryText) {
    InetSocketAddress peer = (InetSocketAddress) connection.getSocket().getRemoteSocketAddress();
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
            equalTo(SERVER_SERVICE_NAME, expectedMappedServiceName()));
  }

  private enum CustomCommand implements ProtocolCommand {
    CUSTOM_PING;

    @Override
    public byte[] getRaw() {
      return "PING".getBytes(US_ASCII);
    }
  }

  private static class TestConnection extends Connection {
    TestConnection(String host, int port) {
      super(host, port);
    }

    void send(ProtocolCommand command) {
      sendCommand(command);
    }

    void send(ProtocolCommand command, byte[] argument) {
      sendCommand(command, argument);
    }
  }
}
