/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.clickhouse.clientv2.v0_8;

import static io.opentelemetry.semconv.DbAttributes.DB_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.clickhouse.client.api.Client;
import com.clickhouse.client.api.ClientException;
import com.clickhouse.client.api.enums.Protocol;
import com.clickhouse.client.api.query.GenericRecord;
import com.clickhouse.client.api.query.QueryResponse;
import com.sun.net.httpserver.HttpServer;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ClickHouseQueryAllTest {

  private static final String QUERY = "select a, b from test_table";
  private static final String SCOPE_NAME = "io.opentelemetry.clickhouse-client-v2-0.8";

  // RowBinaryWithNamesAndTypes: two UInt8 columns named a and b, followed by one row.
  private static final byte[] ROW = {
    2, 1, 'a', 1, 'b', 5, 'U', 'I', 'n', 't', '8', 5, 'U', 'I', 'n', 't', '8', 42, 43
  };
  private static final byte[] TRUNCATED_ROW = Arrays.copyOf(ROW, ROW.length - 1);

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @RegisterExtension static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void queryAllRecordsResponseReadFailure(boolean async) throws Exception {
    try (Client client = clientWithResponse(TRUNCATED_ROW, async)) {
      assertThatThrownBy(() -> client.queryAll(QUERY))
          .isInstanceOf(ClientException.class)
          .hasCauseInstanceOf(EOFException.class);
    }

    assertQueryTelemetry(EOFException.class.getName());
  }

  @Test
  void queryAllReturnsCompleteRows() throws Exception {
    try (Client client = clientWithResponse(ROW, false)) {
      List<GenericRecord> records = client.queryAll(QUERY);
      assertThat(records)
          .singleElement()
          .satisfies(record -> assertThat(record.getInteger("b")).isEqualTo(43));
    }

    assertQueryTelemetry(null);
  }

  @Test
  void directQueryRecordsSuccessBeforeTheResponseIsRead() throws Exception {
    try (Client client = clientWithResponse(TRUNCATED_ROW, false);
        QueryResponse response = client.query(QUERY).get()) {
      assertThat(response.getResultRows()).isEqualTo(1);
      assertQueryTelemetry(null);
    }
  }

  private static Client clientWithResponse(byte[] body, boolean async) throws IOException {
    HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    cleanup.deferCleanup(() -> server.stop(0));
    server.createContext(
        "/",
        exchange -> {
          try {
            exchange.getResponseHeaders().set("X-ClickHouse-Summary", "{\"result_rows\":\"1\"}");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
          } finally {
            exchange.close();
          }
        });
    server.start();
    return new Client.Builder()
        .addEndpoint(Protocol.HTTP, "localhost", server.getAddress().getPort(), false)
        .setUsername("default")
        .setPassword("")
        .useAsyncRequests(async)
        .setOption("compress", "false")
        .build();
  }

  private static void assertQueryTelemetry(String errorType) {
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span -> {
          span.hasName("select test_table")
              .hasKind(SpanKind.CLIENT)
              .hasStatus(errorType == null ? StatusData.unset() : StatusData.error())
              .hasAttributesSatisfying(attributes -> {
                assertThat(attributes.get(ERROR_TYPE)).isEqualTo(errorType);
                assertThat(attributes.get(DB_RESPONSE_STATUS_CODE)).isNull();
              });
        }));
    testing.waitAndAssertMetrics(
        SCOPE_NAME,
        metric ->
            metric
                .hasName("db.client.operation.duration")
                .hasHistogramPointsSatisfying(point ->
                    point
                        .hasCount(1)
                        .hasAttributesSatisfying(attributes -> {
                          assertThat(attributes.get(ERROR_TYPE)).isEqualTo(errorType);
                          assertThat(attributes.get(DB_RESPONSE_STATUS_CODE)).isNull();
                        })));
  }
}
