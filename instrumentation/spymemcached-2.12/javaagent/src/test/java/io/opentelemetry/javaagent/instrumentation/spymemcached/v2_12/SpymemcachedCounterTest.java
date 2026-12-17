/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spymemcached.v2_12;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.DbAttributes.DB_OPERATION_NAME;
import static io.opentelemetry.semconv.DbAttributes.DB_QUERY_TEXT;
import static io.opentelemetry.semconv.DbAttributes.DB_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.DbAttributes.DB_SYSTEM_NAME;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PEER_ADDRESS;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PEER_PORT;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemNameIncubatingValues.MEMCACHED;
import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.util.Collections.singletonList;
import static java.util.concurrent.TimeUnit.SECONDS;
import static net.spy.memcached.ConnectionFactoryBuilder.Protocol.TEXT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import net.spy.memcached.ConnectionFactoryBuilder;
import net.spy.memcached.MemcachedClient;
import net.spy.memcached.ops.OperationException;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SpymemcachedCounterTest {
  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @RegisterExtension static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  @ParameterizedTest
  @CsvSource({
    "incr, SERVER_ERROR out of memory",
    "decr, CLIENT_ERROR bad command line format",
    "incr, ERROR",
    "incr, STORED"
  })
  void initializeMissingCounter(String operation, String reply) throws Exception {
    boolean stored = reply.equals("STORED");
    String errorType = stored ? null : OperationException.class.getName();
    String host = "127.0.0.1";
    try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName(host))) {
      server.setSoTimeout(10_000);
      int port = server.getLocalPort();
      MemcachedClient client =
          new MemcachedClient(
              new ConnectionFactoryBuilder().setProtocol(TEXT).build(),
              singletonList(new InetSocketAddress(host, port)));
      cleanup.deferCleanup(client::shutdown);
      ExecutorService executor = Executors.newSingleThreadExecutor();
      cleanup.deferCleanup(executor::shutdownNow);
      try (Socket socket = server.accept()) {
        socket.setSoTimeout(10_000);
        BufferedReader commands =
            new BufferedReader(new InputStreamReader(socket.getInputStream(), US_ASCII));
        Future<Long> result =
            executor.submit(() ->
                operation.equals("incr")
                    ? client.incr("counter", 1, 7)
                    : client.decr("counter", 1, 7));
        assertThat(commands.readLine()).isEqualTo(operation + " counter 1");
        socket.getOutputStream().write("NOT_FOUND\r\n".getBytes(US_ASCII));
        assertThat(commands.readLine()).startsWith("add counter ");
        assertThat(commands.readLine()).isEqualTo("7");
        socket.getOutputStream().write((reply + "\r\n").getBytes(US_ASCII));
        if (stored) {
          assertThat(result.get(10, SECONDS)).isEqualTo(7);
        } else {
          assertThatThrownBy(() -> result.get(10, SECONDS))
              .hasCauseExactlyInstanceOf(RuntimeException.class)
              .hasRootCauseInstanceOf(OperationException.class);
        }
      }

      testing.waitAndAssertTraces(trace ->
          trace.hasSpansSatisfyingExactly(span ->
              span.hasName(operation + " " + host + ":" + port)
                  .hasKind(SpanKind.CLIENT)
                  .hasNoParent()
                  .hasStatus(stored ? StatusData.unset() : StatusData.error())
                  .hasAttributesSatisfyingExactly(
                      equalTo(DB_SYSTEM_NAME, MEMCACHED),
                      equalTo(DB_OPERATION_NAME, operation),
                      equalTo(DB_QUERY_TEXT, operation + " counter 1 ?"),
                      equalTo(SERVER_ADDRESS, host),
                      equalTo(SERVER_PORT, port),
                      equalTo(NETWORK_PEER_ADDRESS, host),
                      equalTo(NETWORK_PEER_PORT, port),
                      equalTo(ERROR_TYPE, errorType))));
      testing.waitAndAssertMetrics(
          "io.opentelemetry.spymemcached-2.12",
          metric ->
              metric
                  .hasName("db.client.operation.duration")
                  .hasHistogramPointsSatisfying(point ->
                      point
                          .hasCount(1)
                          .hasAttributesSatisfying(
                              equalTo(DB_OPERATION_NAME, operation),
                              equalTo(DB_RESPONSE_STATUS_CODE, null),
                              equalTo(ERROR_TYPE, errorType))));
    }
  }
}
