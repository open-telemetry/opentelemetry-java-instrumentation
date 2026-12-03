/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.clickhouse.clientv1.v0_5;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.DbAttributes.DB_NAMESPACE;
import static io.opentelemetry.semconv.DbAttributes.DB_QUERY_SUMMARY;
import static io.opentelemetry.semconv.DbAttributes.DB_QUERY_TEXT;
import static io.opentelemetry.semconv.DbAttributes.DB_SYSTEM_NAME;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PEER_ADDRESS;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PEER_PORT;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemNameIncubatingValues.CLICKHOUSE;

import com.clickhouse.client.ClickHouseNode;
import com.clickhouse.client.ClickHouseNodes;
import com.clickhouse.client.ClickHouseResponse;
import com.clickhouse.client.TestClickHouseClient;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class ClickHouseClientV1RequestTest {

  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void testCopiedSealedRequestPreservesConfiguredServers() {
    ClickHouseNodes nodes =
        ClickHouseNodes.of("http://first.example:8124,second.example:9123/default");
    TestClickHouseClient client = new TestClickHouseClient();

    CompletableFuture<ClickHouseResponse> response =
        client.read(nodes).query("select * from test_table").seal().copy().execute();
    client.complete();
    response.join();

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("select test_table")
                .hasKind(SpanKind.CLIENT)
                .hasAttributesSatisfyingExactly(
                    equalTo(DB_SYSTEM_NAME, CLICKHOUSE),
                    equalTo(DB_NAMESPACE, "default"),
                    equalTo(SERVER_ADDRESS, "first.example:8124,second.example:9123"),
                    equalTo(NETWORK_PEER_ADDRESS, "first.example"),
                    equalTo(NETWORK_PEER_PORT, 8124L),
                    equalTo(DB_QUERY_TEXT, "select * from test_table"),
                    equalTo(DB_QUERY_SUMMARY, "select test_table"))));
  }

  @Test
  void testAsyncExecuteUsesFinalServer() {
    ClickHouseNode initialServer = ClickHouseNode.of("http://initial.example:8124/default");
    ClickHouseNode finalServer = ClickHouseNode.of("http://final.example:9123/default");
    TestClickHouseClient client = new TestClickHouseClient();

    CompletableFuture<ClickHouseResponse> response =
        client.read(initialServer).query("select * from test_table").execute();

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
                    equalTo(DB_NAMESPACE, "default"),
                    equalTo(SERVER_ADDRESS, "initial.example"),
                    equalTo(SERVER_PORT, 8124),
                    equalTo(NETWORK_PEER_ADDRESS, "final.example"),
                    equalTo(NETWORK_PEER_PORT, 9123L),
                    equalTo(DB_QUERY_TEXT, "select * from test_table"),
                    equalTo(DB_QUERY_SUMMARY, "select test_table"))));
  }
}
