/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.influxdb.v2_4;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.DbAttributes.DB_NAMESPACE;
import static io.opentelemetry.semconv.DbAttributes.DB_OPERATION_NAME;
import static io.opentelemetry.semconv.DbAttributes.DB_QUERY_SUMMARY;
import static io.opentelemetry.semconv.DbAttributes.DB_QUERY_TEXT;
import static io.opentelemetry.semconv.DbAttributes.DB_SYSTEM_NAME;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.influxdb.InfluxDB;
import org.influxdb.InfluxDBFactory;
import org.influxdb.dto.Query;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@SuppressWarnings("deprecation") // createDatabase exercises the legacy client's non-query advice.
class InfluxDbServerPortTest {
  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @ParameterizedTest
  @CsvSource({
    "http://localhost,",
    "http://localhost:80,",
    "https://localhost,",
    "https://localhost:443,",
    "http://localhost:443,443",
    "https://localhost:80,80",
    "http://localhost:8086,8086"
  })
  void reportsOnlyNonDefaultPorts(String url, Long port) {
    OkHttpClient.Builder builder =
        new OkHttpClient.Builder()
            .addInterceptor(chain ->
                new Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        ResponseBody.create(
                            MediaType.parse("application/json"),
                            "{\"results\":[{\"statement_id\":0}]}"))
                    .build());

    try (InfluxDB client = InfluxDBFactory.connect(url, builder)) {
      client.query(new Query("SELECT * FROM cpu", "mydb"));
      client.createDatabase("mydb");
    }

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("SELECT cpu")
                    .hasKind(SpanKind.CLIENT)
                    .hasAttributesSatisfyingExactly(
                        equalTo(DB_SYSTEM_NAME, "influxdb"),
                        equalTo(DB_NAMESPACE, "mydb"),
                        equalTo(DB_QUERY_TEXT, "SELECT * FROM cpu"),
                        equalTo(DB_QUERY_SUMMARY, "SELECT cpu"),
                        equalTo(SERVER_ADDRESS, "localhost"),
                        equalTo(SERVER_PORT, port))),
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("CREATE DATABASE mydb")
                    .hasKind(SpanKind.CLIENT)
                    .hasAttributesSatisfyingExactly(
                        equalTo(DB_SYSTEM_NAME, "influxdb"),
                        equalTo(DB_NAMESPACE, "mydb"),
                        equalTo(DB_OPERATION_NAME, "CREATE DATABASE"),
                        equalTo(SERVER_ADDRESS, "localhost"),
                        equalTo(SERVER_PORT, port))));

    testing.waitAndAssertMetrics(
        "io.opentelemetry.influxdb-2.4",
        metric ->
            metric
                .hasName("db.client.operation.duration")
                .hasHistogramPointsSatisfying(
                    point ->
                        point
                            .hasCount(1)
                            .hasAttributesSatisfyingExactly(
                                equalTo(DB_SYSTEM_NAME, "influxdb"),
                                equalTo(DB_NAMESPACE, "mydb"),
                                equalTo(DB_QUERY_SUMMARY, "SELECT cpu"),
                                equalTo(SERVER_ADDRESS, "localhost"),
                                equalTo(SERVER_PORT, port)),
                    point ->
                        point
                            .hasCount(1)
                            .hasAttributesSatisfyingExactly(
                                equalTo(DB_SYSTEM_NAME, "influxdb"),
                                equalTo(DB_NAMESPACE, "mydb"),
                                equalTo(DB_OPERATION_NAME, "CREATE DATABASE"),
                                equalTo(SERVER_ADDRESS, "localhost"),
                                equalTo(SERVER_PORT, port))));
  }
}
