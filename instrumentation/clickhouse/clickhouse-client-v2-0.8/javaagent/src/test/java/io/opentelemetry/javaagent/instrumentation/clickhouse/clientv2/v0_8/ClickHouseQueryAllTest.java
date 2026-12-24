/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.clickhouse.clientv2.v0_8;

import static io.opentelemetry.semconv.DbAttributes.DB_QUERY_SUMMARY;
import static io.opentelemetry.semconv.DbAttributes.DB_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Arrays.asList;
import static java.util.Collections.singletonList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.clickhouse.client.api.Client;
import com.clickhouse.client.api.ClientException;
import com.clickhouse.client.api.ServerException;
import com.clickhouse.client.api.enums.Protocol;
import com.clickhouse.client.api.metadata.TableSchema;
import com.clickhouse.client.api.query.GenericRecord;
import com.clickhouse.client.api.query.QueryResponse;
import com.sun.net.httpserver.HttpServer;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.HistogramPointAssert;
import io.opentelemetry.sdk.testing.assertj.TraceAssert;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.io.BufferedReader;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ClickHouseQueryAllTest {

  private static final String QUERY = "select a, b from test_table";
  private static final String REJECTED_QUERY = "select * from missing_table";
  private static final String SERVER_ERROR_CODE = "60";
  private static final String SCOPE_NAME = "io.opentelemetry.clickhouse-client-v2-0.8";

  // RowBinaryWithNamesAndTypes: two UInt8 columns named a and b, followed by one row.
  private static final byte[] ROW = {
    2, 1, 'a', 1, 'b', 5, 'U', 'I', 'n', 't', '8', 5, 'U', 'I', 'n', 't', '8', 42, 43
  };
  private static final byte[] TRUNCATED_ROW = Arrays.copyOf(ROW, ROW.length - 1);
  private static final byte[] SCHEMA =
      ("name=a\ttype=UInt8\tdefault_type=\n" + "name=b\ttype=UInt8\tdefault_type=\n")
          .getBytes(UTF_8);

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

    assertQueryTelemetry("select test_table", EOFException.class.getName(), null);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void queryAllRecordsServerRejection(boolean async) throws Exception {
    try (Client client = clientWithResponse(ROW, async)) {
      assertThatThrownBy(() -> client.queryAll(REJECTED_QUERY))
          .isInstanceOf(ClientException.class)
          .hasRootCauseInstanceOf(ServerException.class);
    }

    assertQueryTelemetry("select missing_table", SERVER_ERROR_CODE, SERVER_ERROR_CODE);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void queryAllDoesNotRecordAllocatorQueryServerCode(boolean async) throws Exception {
    try (Client client = clientWithResponse(ROW, async)) {
      TableSchema schema = client.getTableSchemaFromQuery(QUERY);
      client.register(TestRow.class, schema);
      testing.waitForTraces(1);
      testing.clearData();

      assertThatThrownBy(() ->
              client.queryAll(
                  QUERY,
                  TestRow.class,
                  schema,
                  () -> {
                    cleanup.deferCleanup(client.query(REJECTED_QUERY).join());
                    return new TestRow();
                  }))
          .isInstanceOf(ClientException.class)
          .hasRootCauseInstanceOf(ServerException.class);
    }

    String allocatorError = ClientException.class.getName();
    testing.waitAndAssertSortedTraces(
        Comparator.comparing(trace -> trace.get(0).getName()),
        queryTrace("select missing_table", SERVER_ERROR_CODE, SERVER_ERROR_CODE),
        queryTrace("select test_table", allocatorError, null));
    assertDurationMetric(
        asList(
            durationPoint("select missing_table", SERVER_ERROR_CODE, SERVER_ERROR_CODE),
            durationPoint("select test_table", allocatorError, null)));
  }

  @Test
  void queryAllReturnsCompleteRows() throws Exception {
    try (Client client = clientWithResponse(ROW, false)) {
      List<GenericRecord> records = client.queryAll(QUERY);
      assertThat(records)
          .singleElement()
          .satisfies(record -> assertThat(record.getInteger("b")).isEqualTo(43));
    }

    assertQueryTelemetry("select test_table", null, null);
  }

  @Test
  void directQueryRecordsSuccessBeforeTheResponseIsRead() throws Exception {
    try (Client client = clientWithResponse(TRUNCATED_ROW, false);
        QueryResponse response = client.query(QUERY).get()) {
      assertThat(response.getResultRows()).isEqualTo(1);
      assertQueryTelemetry("select test_table", null, null);
    }
  }

  private static Client clientWithResponse(byte[] body, boolean async) throws IOException {
    HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    cleanup.deferCleanup(() -> server.stop(0));
    server.createContext(
        "/",
        exchange -> {
          try {
            String query =
                new BufferedReader(new InputStreamReader(exchange.getRequestBody(), UTF_8))
                    .readLine();
            int status = 200;
            byte[] response = body;
            if (REJECTED_QUERY.equals(query)) {
              status = 404;
              response =
                  ("Code: " + SERVER_ERROR_CODE + ". DB::Exception: Unknown table").getBytes(UTF_8);
              exchange.getResponseHeaders().set("X-ClickHouse-Exception-Code", SERVER_ERROR_CODE);
            } else if (query != null && query.startsWith("DESC (" + QUERY + ")")) {
              response = SCHEMA;
            } else {
              exchange.getResponseHeaders().set("X-ClickHouse-Summary", "{\"result_rows\":\"1\"}");
            }
            exchange.sendResponseHeaders(status, response.length);
            exchange.getResponseBody().write(response);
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

  private static void assertQueryTelemetry(String summary, String errorType, String statusCode) {
    testing.waitAndAssertTraces(queryTrace(summary, errorType, statusCode));
    assertDurationMetric(singletonList(durationPoint(summary, errorType, statusCode)));
  }

  private static Consumer<TraceAssert> queryTrace(
      String name, String errorType, String statusCode) {
    return trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName(name)
                .hasKind(SpanKind.CLIENT)
                .hasStatus(errorType == null ? StatusData.unset() : StatusData.error())
                .hasAttributesSatisfying(attributes -> {
                  assertThat(attributes.get(ERROR_TYPE)).isEqualTo(errorType);
                  assertThat(attributes.get(DB_RESPONSE_STATUS_CODE)).isEqualTo(statusCode);
                }));
  }

  private static void assertDurationMetric(List<Consumer<HistogramPointAssert>> points) {
    testing.waitAndAssertMetrics(
        SCOPE_NAME,
        metric ->
            metric.hasName("db.client.operation.duration").hasHistogramPointsSatisfying(points));
  }

  private static Consumer<HistogramPointAssert> durationPoint(
      String summary, String errorType, String statusCode) {
    return point ->
        point
            .hasCount(1)
            .hasAttributesSatisfying(attributes -> {
              assertThat(attributes.get(DB_QUERY_SUMMARY)).isEqualTo(summary);
              assertThat(attributes.get(ERROR_TYPE)).isEqualTo(errorType);
              assertThat(attributes.get(DB_RESPONSE_STATUS_CODE)).isEqualTo(statusCode);
            });
  }

  public static class TestRow {
    private int columnA;
    private int columnB;

    public int getA() {
      return columnA;
    }

    public void setA(int a) {
      columnA = a;
    }

    public int getB() {
      return columnB;
    }

    public void setB(int b) {
      columnB = b;
    }
  }
}
