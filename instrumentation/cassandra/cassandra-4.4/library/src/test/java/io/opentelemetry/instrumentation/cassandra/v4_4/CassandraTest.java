/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.cassandra.v4_4;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.datastax.oss.driver.api.core.CqlSession;
import com.datastax.oss.driver.api.core.cql.AsyncResultSet;
import com.datastax.oss.driver.api.core.cql.SimpleStatement;
import com.datastax.oss.driver.api.core.servererrors.InvalidQueryException;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import io.opentelemetry.testing.cassandra.v4_4.AbstractCassandra44Test;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class CassandraTest extends AbstractCassandra44Test {

  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @Test
  void executeAsyncThrowsSynchronously() {
    CqlSession session = getSession(null);
    cleanup.deferCleanup(session);
    SimpleStatement statement =
        SimpleStatement.newInstance("SELECT * FROM system.local")
            .setExecutionProfileName("missing-profile");

    testing.runWithSpan(
        "parent",
        () -> {
          assertThatThrownBy(() -> session.executeAsync(statement))
              .isExactlyInstanceOf(IllegalArgumentException.class)
              .hasMessageContaining("missing-profile");
          testing.runWithSpan("after failure", () -> {});
        });

    String errorType = IllegalArgumentException.class.getName();
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasNoParent(),
            span ->
                span.hasName("SELECT system.local")
                    .hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasStatus(StatusData.error())
                    .hasAttribute(ERROR_TYPE, errorType),
            span -> span.hasName("after failure").hasParent(trace.getSpan(0))));
    assertThat(testing.metrics())
        .filteredOn(metric -> metric.getName().equals("db.client.operation.duration"))
        .singleElement()
        .satisfies(metric ->
            assertThat(metric)
                .hasHistogramPointsSatisfying(
                    point -> point.hasCount(1).hasAttribute(ERROR_TYPE, errorType)));
  }

  @Test
  void executeAsyncCompletesExceptionally() {
    CqlSession session = getSession(null);
    cleanup.deferCleanup(session);

    CompletionStage<AsyncResultSet> stage =
        session.executeAsync("SELECT * FROM system.otel_missing");
    assertThatThrownBy(() -> stage.toCompletableFuture().join())
        .isInstanceOf(CompletionException.class)
        .hasCauseInstanceOf(InvalidQueryException.class);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("SELECT system.otel_missing")
                .hasKind(SpanKind.CLIENT)
                .hasStatus(StatusData.error())
                .hasAttribute(ERROR_TYPE, InvalidQueryException.class.getName())));
  }

  @Override
  protected String getInstrumentationName() {
    return "io.opentelemetry.cassandra-4.4";
  }

  @Override
  protected InstrumentationExtension testing() {
    return testing;
  }

  @Override
  protected CqlSession wrap(CqlSession session, List<InetSocketAddress> contactPoints) {
    return CassandraTelemetry.create(testing.getOpenTelemetry()).instrument(session, contactPoints);
  }
}
