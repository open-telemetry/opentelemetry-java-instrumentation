/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.clickhouse.clientv1.v0_5;

import static io.opentelemetry.instrumentation.testing.junit.db.DbClientMetricsTestUtil.assertDurationMetric;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.DbAttributes.DB_NAMESPACE;
import static io.opentelemetry.semconv.DbAttributes.DB_QUERY_SUMMARY;
import static io.opentelemetry.semconv.DbAttributes.DB_QUERY_TEXT;
import static io.opentelemetry.semconv.DbAttributes.DB_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.DbAttributes.DB_SYSTEM_NAME;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PEER_ADDRESS;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PEER_PORT;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemNameIncubatingValues.CLICKHOUSE;
import static java.util.Collections.singletonMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.clickhouse.client.ClickHouseClient;
import com.clickhouse.client.ClickHouseException;
import com.clickhouse.client.ClickHouseNode;
import com.clickhouse.client.ClickHouseParameterizedQuery;
import com.clickhouse.client.ClickHouseRequest;
import com.clickhouse.client.ClickHouseResponse;
import com.clickhouse.client.ClickHouseResponseSummary;
import com.clickhouse.client.TestClickHouseClient;
import com.clickhouse.data.ClickHouseFormat;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.test.utils.PortUtils;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.testcontainers.containers.GenericContainer;

@SuppressWarnings("deprecation") // using deprecated semconv
class ClickHouseClientV1Test {

  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @RegisterExtension static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  private static final GenericContainer<?> clickhouseServer =
      new GenericContainer<>("clickhouse/clickhouse-server:24.4.2").withExposedPorts(8123);

  private static final String DATABASE_NAME = "default";
  private static final String TABLE_NAME = "test_table";
  private static int port;
  private static String host;
  private static ClickHouseNode server;
  private static ClickHouseClient client;

  @BeforeAll
  static void setup() throws ClickHouseException {
    clickhouseServer.start();
    cleanup.deferAfterAll(clickhouseServer::stop);
    port = clickhouseServer.getMappedPort(8123);
    host = clickhouseServer.getHost();
    server = ClickHouseNode.of("http://" + host + ":" + port + "/" + DATABASE_NAME + "?compress=0");
    client = ClickHouseClient.builder().build();
    cleanup.deferAfterAll(client);

    ClickHouseResponse response =
        client
            .read(server)
            .query("create table if not exists " + TABLE_NAME + "(s String) engine=Memory")
            .executeAndWait();
    response.close();

    // wait for CREATE operation
    testing.waitForTraces(1);
  }

  @Test
  void testConnectionStringWithoutDatabaseSpecifiedStillGeneratesSpans()
      throws ClickHouseException {
    ClickHouseNode server = ClickHouseNode.of("http://" + host + ":" + port + "?compress=0");
    ClickHouseClient client = ClickHouseClient.builder().build();
    cleanup.deferCleanup(client);

    ClickHouseResponse response =
        client
            .read(server)
            .format(ClickHouseFormat.RowBinaryWithNamesAndTypes)
            .query("select * from " + TABLE_NAME)
            .executeAndWait();
    response.close();

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("select test_table")
                .hasKind(SpanKind.CLIENT)
                .hasNoParent()
                .hasAttributesSatisfyingExactly(
                    equalTo(DB_SYSTEM_NAME, CLICKHOUSE),
                    equalTo(DB_NAMESPACE, DATABASE_NAME),
                    equalTo(SERVER_ADDRESS, host),
                    equalTo(SERVER_PORT, port),
                    equalTo(NETWORK_PEER_ADDRESS, host),
                    equalTo(NETWORK_PEER_PORT, (long) port),
                    equalTo(DB_QUERY_TEXT, "select * from " + TABLE_NAME),
                    equalTo(DB_QUERY_SUMMARY, "select test_table"))));

    assertDurationMetric(
        testing,
        "io.opentelemetry.clickhouse-client-v1-0.5",
        DB_SYSTEM_NAME,
        DB_QUERY_SUMMARY,
        DB_NAMESPACE,
        NETWORK_PEER_ADDRESS,
        NETWORK_PEER_PORT,
        SERVER_ADDRESS,
        SERVER_PORT);
  }

  @Test
  void testExecuteAndWaitWithStringQuery() throws ClickHouseException {
    testing.runWithSpan(
        "parent",
        () -> {
          ClickHouseResponse response;
          response =
              client
                  .write(server)
                  .query("insert into " + TABLE_NAME + " values('1')('2')('3')")
                  .executeAndWait();
          response.close();

          response =
              client
                  .read(server)
                  .format(ClickHouseFormat.RowBinaryWithNamesAndTypes)
                  .query("select * from " + TABLE_NAME)
                  .executeAndWait();
          response.close();
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasNoParent().hasTotalAttributeCount(0),
            span ->
                span.hasName("insert test_table")
                    .hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(
                        equalTo(DB_SYSTEM_NAME, CLICKHOUSE),
                        equalTo(DB_NAMESPACE, DATABASE_NAME),
                        equalTo(SERVER_ADDRESS, host),
                        equalTo(SERVER_PORT, port),
                        equalTo(NETWORK_PEER_ADDRESS, host),
                        equalTo(NETWORK_PEER_PORT, (long) port),
                        equalTo(DB_QUERY_TEXT, "insert into " + TABLE_NAME + " values(?)(?)(?)"),
                        equalTo(DB_QUERY_SUMMARY, "insert test_table")),
            span ->
                span.hasName("select test_table")
                    .hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(
                        equalTo(DB_SYSTEM_NAME, CLICKHOUSE),
                        equalTo(DB_NAMESPACE, DATABASE_NAME),
                        equalTo(SERVER_ADDRESS, host),
                        equalTo(SERVER_PORT, port),
                        equalTo(NETWORK_PEER_ADDRESS, host),
                        equalTo(NETWORK_PEER_PORT, (long) port),
                        equalTo(DB_QUERY_TEXT, "select * from " + TABLE_NAME),
                        equalTo(DB_QUERY_SUMMARY, "select test_table"))));
  }

  @Test
  void testExecuteAndWaitWithStringQueryAndId() throws ClickHouseException {
    testing.runWithSpan(
        "parent",
        () -> {
          ClickHouseResponse response =
              client
                  .read(server)
                  .format(ClickHouseFormat.RowBinaryWithNamesAndTypes)
                  .query("select * from " + TABLE_NAME, "test_query_id")
                  .executeAndWait();
          response.close();
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasNoParent().hasTotalAttributeCount(0),
            span ->
                span.hasName("select test_table")
                    .hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(
                        equalTo(DB_SYSTEM_NAME, CLICKHOUSE),
                        equalTo(DB_NAMESPACE, DATABASE_NAME),
                        equalTo(SERVER_ADDRESS, host),
                        equalTo(SERVER_PORT, port),
                        equalTo(NETWORK_PEER_ADDRESS, host),
                        equalTo(NETWORK_PEER_PORT, (long) port),
                        equalTo(DB_QUERY_TEXT, "select * from " + TABLE_NAME),
                        equalTo(DB_QUERY_SUMMARY, "select test_table"))));
  }

  @Test
  void testClientConnectionFailureCapturesResponseStatus() {
    int unavailablePort = PortUtils.findOpenPort();
    ClickHouseNode unavailableServer =
        ClickHouseNode.of("http://127.0.0.1:" + unavailablePort + "/default?compress=0");
    Throwable thrown =
        catchThrowable(() -> {
          ClickHouseResponse response =
              client
                  .read(unavailableServer)
                  .query("select * from non_existent_table")
                  .executeAndWait();
          response.close();
        });

    assertThat(thrown).isInstanceOf(ClickHouseException.class);
    assertThat(((ClickHouseException) thrown).getErrorCode()).isEqualTo(210);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("select non_existent_table")
                .hasKind(SpanKind.CLIENT)
                .hasStatus(StatusData.error())
                .hasException(thrown)
                .hasAttributesSatisfyingExactly(
                    equalTo(DB_SYSTEM_NAME, CLICKHOUSE),
                    equalTo(DB_NAMESPACE, DATABASE_NAME),
                    equalTo(SERVER_ADDRESS, "127.0.0.1"),
                    equalTo(SERVER_PORT, unavailablePort),
                    equalTo(NETWORK_PEER_ADDRESS, "127.0.0.1"),
                    equalTo(NETWORK_PEER_PORT, unavailablePort),
                    equalTo(DB_QUERY_TEXT, "select * from non_existent_table"),
                    equalTo(DB_QUERY_SUMMARY, "select non_existent_table"),
                    equalTo(ERROR_TYPE, "210"),
                    equalTo(DB_RESPONSE_STATUS_CODE, "210"))));

    assertDurationMetric(
        testing,
        "io.opentelemetry.clickhouse-client-v1-0.5",
        DB_SYSTEM_NAME,
        DB_QUERY_SUMMARY,
        DB_NAMESPACE,
        DB_RESPONSE_STATUS_CODE,
        ERROR_TYPE,
        NETWORK_PEER_ADDRESS,
        NETWORK_PEER_PORT,
        SERVER_ADDRESS,
        SERVER_PORT);
    testing.waitAndAssertMetrics(
        "io.opentelemetry.clickhouse-client-v1-0.5",
        metric ->
            metric
                .hasName("db.client.operation.duration")
                .hasHistogramPointsSatisfying(point ->
                    point
                        .hasAttribute(DB_RESPONSE_STATUS_CODE, "210")
                        .hasAttribute(ERROR_TYPE, "210")));
  }

  @Test
  void testExecuteAndWaitThrowsException() {
    Throwable thrown =
        catchThrowable(() -> {
          ClickHouseResponse response =
              client
                  .read(server)
                  .format(ClickHouseFormat.RowBinaryWithNamesAndTypes)
                  .query("select * from non_existent_table")
                  .executeAndWait();
          response.close();
        });

    assertThat(thrown).isInstanceOf(ClickHouseException.class);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("select non_existent_table")
                .hasKind(SpanKind.CLIENT)
                .hasStatus(StatusData.error())
                .hasException(thrown)
                .hasAttributesSatisfyingExactly(
                    equalTo(DB_SYSTEM_NAME, CLICKHOUSE),
                    equalTo(DB_NAMESPACE, DATABASE_NAME),
                    equalTo(SERVER_ADDRESS, host),
                    equalTo(SERVER_PORT, port),
                    equalTo(NETWORK_PEER_ADDRESS, host),
                    equalTo(NETWORK_PEER_PORT, (long) port),
                    equalTo(DB_QUERY_TEXT, "select * from non_existent_table"),
                    equalTo(DB_QUERY_SUMMARY, "select non_existent_table"),
                    equalTo(ERROR_TYPE, "60"),
                    equalTo(DB_RESPONSE_STATUS_CODE, "60"))));

    assertDurationMetric(
        testing,
        "io.opentelemetry.clickhouse-client-v1-0.5",
        DB_SYSTEM_NAME,
        DB_QUERY_SUMMARY,
        DB_NAMESPACE,
        DB_RESPONSE_STATUS_CODE,
        ERROR_TYPE,
        NETWORK_PEER_ADDRESS,
        NETWORK_PEER_PORT,
        SERVER_ADDRESS,
        SERVER_PORT);
    testing.waitAndAssertMetrics(
        "io.opentelemetry.clickhouse-client-v1-0.5",
        metric ->
            metric
                .hasName("db.client.operation.duration")
                .hasHistogramPointsSatisfying(point ->
                    point
                        .hasAttribute(DB_RESPONSE_STATUS_CODE, "60")
                        .hasAttribute(ERROR_TYPE, "60")));
  }

  @Test
  void testAsyncExecuteQuery() {
    CompletableFuture<ClickHouseResponse> response =
        client
            .read(server)
            .format(ClickHouseFormat.RowBinaryWithNamesAndTypes)
            .query("select * from " + TABLE_NAME)
            .execute();

    ClickHouseResponse result = response.join();
    assertThat(result).isNotNull();
    result.close();

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("select test_table")
                .hasKind(SpanKind.CLIENT)
                .hasAttributesSatisfyingExactly(
                    equalTo(DB_SYSTEM_NAME, CLICKHOUSE),
                    equalTo(DB_NAMESPACE, DATABASE_NAME),
                    equalTo(SERVER_ADDRESS, host),
                    equalTo(SERVER_PORT, port),
                    equalTo(NETWORK_PEER_ADDRESS, host),
                    equalTo(NETWORK_PEER_PORT, (long) port),
                    equalTo(DB_QUERY_TEXT, "select * from " + TABLE_NAME),
                    equalTo(DB_QUERY_SUMMARY, "select test_table"))));
  }

  @Test
  void testAsyncExecuteUsesFinalServer() {
    ClickHouseNode initialServer = ClickHouseNode.of("http://initial.example:8124/default");
    ClickHouseNode finalServer = ClickHouseNode.of("http://final.example:9123/default");
    TestClickHouseClient client = new TestClickHouseClient();

    CompletableFuture<ClickHouseResponse> response =
        client.read(initialServer).query("select * from " + TABLE_NAME).execute();

    client.failOverTo(finalServer);
    assertThat(testing.spans()).isEmpty();
    client.complete();
    response.join();

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("select test_table")
                .hasKind(SpanKind.CLIENT)
                .hasAttributesSatisfyingExactly(
                    equalTo(DB_SYSTEM_NAME, CLICKHOUSE),
                    equalTo(DB_NAMESPACE, DATABASE_NAME),
                    equalTo(SERVER_ADDRESS, "initial.example"),
                    equalTo(SERVER_PORT, 8124),
                    equalTo(NETWORK_PEER_ADDRESS, "final.example"),
                    equalTo(NETWORK_PEER_PORT, 9123L),
                    equalTo(DB_QUERY_TEXT, "select * from " + TABLE_NAME),
                    equalTo(DB_QUERY_SUMMARY, "select test_table"))));
  }

  @Test
  void testSendQuery() {
    testing.runWithSpan(
        "parent",
        () -> {
          CompletableFuture<List<ClickHouseResponseSummary>> future =
              ClickHouseClient.send(server, "select * from " + TABLE_NAME + " limit 1");
          List<ClickHouseResponseSummary> results = future.join();
          assertThat(results).hasSize(1);
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasNoParent().hasTotalAttributeCount(0),
            span ->
                span.hasName("select test_table")
                    .hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(
                        equalTo(DB_SYSTEM_NAME, CLICKHOUSE),
                        equalTo(DB_NAMESPACE, DATABASE_NAME),
                        equalTo(SERVER_ADDRESS, host),
                        equalTo(SERVER_PORT, port),
                        equalTo(NETWORK_PEER_ADDRESS, host),
                        equalTo(NETWORK_PEER_PORT, (long) port),
                        equalTo(DB_QUERY_TEXT, "select * from " + TABLE_NAME + " limit ?"),
                        equalTo(DB_QUERY_SUMMARY, "select test_table"))));
  }

  @Test
  void testSendMultipleQueries() {
    testing.runWithSpan(
        "parent",
        () -> {
          CompletableFuture<List<ClickHouseResponseSummary>> future =
              ClickHouseClient.send(
                  server,
                  "insert into " + TABLE_NAME + " values('1')('2')('3')",
                  "select * from " + TABLE_NAME + " limit 1");
          List<ClickHouseResponseSummary> results = future.join();
          assertThat(results).hasSize(2);
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasNoParent().hasTotalAttributeCount(0),
            span ->
                span.hasName("insert test_table")
                    .hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(
                        equalTo(DB_SYSTEM_NAME, CLICKHOUSE),
                        equalTo(DB_NAMESPACE, DATABASE_NAME),
                        equalTo(SERVER_ADDRESS, host),
                        equalTo(SERVER_PORT, port),
                        equalTo(NETWORK_PEER_ADDRESS, host),
                        equalTo(NETWORK_PEER_PORT, (long) port),
                        equalTo(DB_QUERY_TEXT, "insert into " + TABLE_NAME + " values(?)(?)(?)"),
                        equalTo(DB_QUERY_SUMMARY, "insert test_table")),
            span ->
                span.hasName("select test_table")
                    .hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(
                        equalTo(DB_SYSTEM_NAME, CLICKHOUSE),
                        equalTo(DB_NAMESPACE, DATABASE_NAME),
                        equalTo(SERVER_ADDRESS, host),
                        equalTo(SERVER_PORT, port),
                        equalTo(NETWORK_PEER_ADDRESS, host),
                        equalTo(NETWORK_PEER_PORT, (long) port),
                        equalTo(DB_QUERY_TEXT, "select * from " + TABLE_NAME + " limit ?"),
                        equalTo(DB_QUERY_SUMMARY, "select test_table"))));
  }

  @Test
  void testParameterizedQueryInput() throws ClickHouseException {
    ClickHouseRequest<?> request =
        client.read(server).format(ClickHouseFormat.RowBinaryWithNamesAndTypes);
    Map<String, String> parameters = new LinkedHashMap<>();
    parameters.put("val1", "1");
    parameters.put("val2", "2");
    parameters.put("val3", "3");

    testing.runWithSpan(
        "parent",
        () -> {
          ClickHouseResponse response =
              client
                  .write(server)
                  .query(
                      ClickHouseParameterizedQuery.of(
                          request.getConfig(),
                          "insert into " + TABLE_NAME + " values(:val1)(:val2)(:val3)"))
                  .params(Collections.unmodifiableMap(parameters))
                  .executeAndWait();
          response.close();

          response =
              request
                  .query(
                      ClickHouseParameterizedQuery.of(
                          request.getConfig(), "select * from " + TABLE_NAME + " where s=:val"))
                  .params(singletonMap("val", "'2'"))
                  .executeAndWait();
          response.close();
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasNoParent().hasTotalAttributeCount(0),
            span ->
                span.hasName("insert test_table")
                    .hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(
                        equalTo(DB_SYSTEM_NAME, CLICKHOUSE),
                        equalTo(DB_NAMESPACE, DATABASE_NAME),
                        equalTo(SERVER_ADDRESS, host),
                        equalTo(SERVER_PORT, port),
                        equalTo(NETWORK_PEER_ADDRESS, host),
                        equalTo(NETWORK_PEER_PORT, (long) port),
                        equalTo(
                            DB_QUERY_TEXT,
                            "insert into " + TABLE_NAME + " values(:val1)(:val2)(:val3)"),
                        equalTo(DB_QUERY_SUMMARY, "insert test_table")),
            span ->
                span.hasName("select test_table")
                    .hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(
                        equalTo(DB_SYSTEM_NAME, CLICKHOUSE),
                        equalTo(DB_NAMESPACE, DATABASE_NAME),
                        equalTo(SERVER_ADDRESS, host),
                        equalTo(SERVER_PORT, port),
                        equalTo(NETWORK_PEER_ADDRESS, host),
                        equalTo(NETWORK_PEER_PORT, (long) port),
                        equalTo(DB_QUERY_TEXT, "select * from " + TABLE_NAME + " where s=:val"),
                        equalTo(DB_QUERY_SUMMARY, "select test_table"))));
  }

  // regression test for
  // https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/13019
  // {s:String} used in the query really a syntax error, should be {s: String}. This test verifies
  // that this syntax error isn't detected when running with the agent as it is also ignored when
  // running without the agent.
  @Test
  void testPlaceholderQueryInput() {
    ClickHouseRequest<?> request =
        client.read(server).format(ClickHouseFormat.RowBinaryWithNamesAndTypes);
    testing.runWithSpan(
        "parent",
        () -> {
          ClickHouseResponse response =
              request
                  // {s:String} is really a syntax error should be {s: String}
                  .query("select * from " + TABLE_NAME + " where s={s:String}")
                  .settings(singletonMap("param_s", "" + Instant.now().getEpochSecond()))
                  .execute()
                  .join();
          response.close();
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasNoParent().hasTotalAttributeCount(0),
            span ->
                span.hasName("select test_table")
                    .hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(
                        equalTo(DB_SYSTEM_NAME, CLICKHOUSE),
                        equalTo(DB_NAMESPACE, DATABASE_NAME),
                        equalTo(SERVER_ADDRESS, host),
                        equalTo(SERVER_PORT, port),
                        equalTo(NETWORK_PEER_ADDRESS, host),
                        equalTo(NETWORK_PEER_PORT, (long) port),
                        equalTo(
                            DB_QUERY_TEXT, "select * from " + TABLE_NAME + " where s={s:String}"),
                        equalTo(DB_QUERY_SUMMARY, "select test_table"))));
  }
}
