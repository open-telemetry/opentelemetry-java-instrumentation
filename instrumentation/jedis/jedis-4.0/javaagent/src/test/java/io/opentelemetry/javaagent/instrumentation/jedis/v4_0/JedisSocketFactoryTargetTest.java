/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jedis.v4_0;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.DbAttributes.DB_NAMESPACE;
import static io.opentelemetry.semconv.DbAttributes.DB_OPERATION_NAME;
import static io.opentelemetry.semconv.DbAttributes.DB_QUERY_TEXT;
import static io.opentelemetry.semconv.DbAttributes.DB_SYSTEM_NAME;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PEER_ADDRESS;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PEER_PORT;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemNameIncubatingValues.REDIS;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.TraceAssert;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.function.Consumer;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import redis.clients.jedis.Connection;
import redis.clients.jedis.DefaultJedisClientConfig;
import redis.clients.jedis.DefaultJedisSocketFactory;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.Pipeline;
import redis.clients.jedis.Response;

class JedisSocketFactoryTargetTest {
  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void refreshesTargetOnlyWhenReconnecting(boolean reconnect) throws IOException {
    HostAndPort original = new HostAndPort("original", 6380);
    HostAndPort replacement = new HostAndPort("replacement", 6381);
    InetAddress loopback = InetAddress.getLoopbackAddress();
    String ip = loopback.getHostAddress();
    try (ServerSocket originalServer = new ServerSocket(0, 1, loopback);
        ServerSocket replacementServer = new ServerSocket(0, 1, loopback)) {
      originalServer.setSoTimeout(5000);
      replacementServer.setSoTimeout(5000);
      int originalPeerPort = originalServer.getLocalPort();
      int replacementPeerPort = replacementServer.getLocalPort();
      DefaultJedisClientConfig clientConfig =
          DefaultJedisClientConfig.builder()
              .hostAndPortMapper(target ->
                  new HostAndPort(
                      ip, original.equals(target) ? originalPeerPort : replacementPeerPort))
              .build();
      DefaultJedisSocketFactory socketFactory =
          new DefaultJedisSocketFactory(original, clientConfig);
      try (Jedis jedis = new Jedis(socketFactory)) {
        Connection connection = jedis.getConnection();
        connection.connect();
        try (Socket originalPeer = originalServer.accept()) {
          String replies = reconnect ? "+OK\r\n" : "+OK\r\n+OK\r\n";
          originalPeer.getOutputStream().write(replies.getBytes(UTF_8));
          Pipeline pipeline = jedis.pipelined();
          Response<String> queued = pipeline.set("queued", "value");
          socketFactory.updateHostAndPort(replacement);
          pipeline.sync();
          assertThat(queued.get()).isEqualTo("OK");

          if (reconnect) {
            connection.disconnect();
            connection.connect();
            try (Socket replacementPeer = replacementServer.accept()) {
              replacementPeer.getOutputStream().write("+OK\r\n".getBytes(UTF_8));
              assertThat(jedis.set("after", "value")).isEqualTo("OK");
            }
          } else {
            assertThat(jedis.set("after", "value")).isEqualTo("OK");
          }
        }
      }

      testing.waitAndAssertTraces(
          setTrace("queued", original, ip, originalPeerPort),
          setTrace(
              "after",
              reconnect ? replacement : original,
              ip,
              reconnect ? replacementPeerPort : originalPeerPort));
    }
  }

  private static Consumer<TraceAssert> setTrace(
      String key, HostAndPort target, String ip, int peerPort) {
    return trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("SET " + target)
                .hasKind(SpanKind.CLIENT)
                .hasAttributesSatisfyingExactly(
                    equalTo(DB_SYSTEM_NAME, REDIS),
                    equalTo(DB_QUERY_TEXT, "SET " + key + " ?"),
                    equalTo(DB_OPERATION_NAME, "SET"),
                    equalTo(DB_NAMESPACE, "0"),
                    equalTo(SERVER_ADDRESS, target.getHost()),
                    equalTo(SERVER_PORT, target.getPort()),
                    equalTo(NETWORK_PEER_PORT, peerPort),
                    equalTo(NETWORK_PEER_ADDRESS, ip)));
  }
}
