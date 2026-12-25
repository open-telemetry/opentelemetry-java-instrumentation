/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.cassandra.v4_4;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.DbAttributes.DB_COLLECTION_NAME;
import static io.opentelemetry.semconv.DbAttributes.DB_OPERATION_NAME;
import static io.opentelemetry.semconv.DbAttributes.DB_QUERY_SUMMARY;
import static io.opentelemetry.semconv.DbAttributes.DB_QUERY_TEXT;
import static io.opentelemetry.semconv.DbAttributes.DB_SYSTEM_NAME;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PEER_ADDRESS;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PEER_PORT;
import static io.opentelemetry.semconv.incubating.CassandraIncubatingAttributes.CASSANDRA_COORDINATOR_DC;
import static io.opentelemetry.semconv.incubating.CassandraIncubatingAttributes.CASSANDRA_COORDINATOR_ID;
import static io.opentelemetry.semconv.incubating.CassandraIncubatingAttributes.CASSANDRA_QUERY_IDEMPOTENT;
import static io.opentelemetry.semconv.incubating.CassandraIncubatingAttributes.CASSANDRA_SPECULATIVE_EXECUTION_COUNT;
import static java.util.Collections.singletonList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.datastax.dse.driver.api.core.cql.reactive.ReactiveResultSet;
import com.datastax.dse.driver.api.core.cql.reactive.ReactiveRow;
import com.datastax.oss.driver.api.core.CqlSession;
import com.datastax.oss.driver.api.core.DriverTimeoutException;
import com.datastax.oss.driver.api.core.cql.AsyncResultSet;
import com.datastax.oss.driver.api.core.cql.ColumnDefinitions;
import com.datastax.oss.driver.api.core.cql.ExecutionInfo;
import com.datastax.oss.driver.api.core.cql.Row;
import com.datastax.oss.driver.api.core.cql.SimpleStatement;
import com.datastax.oss.driver.api.core.metadata.Node;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.cassandra.v4_4.internal.CassandraNetworkPeer;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Answers;
import org.reactivestreams.Subscriber;
import org.reactivestreams.Subscription;

class CassandraReactiveTest {
  private static final String QUERY = "SELECT * FROM system.local";
  private static final ContextKey<String> CONTEXT_KEY = ContextKey.named("caller");

  @RegisterExtension
  static final LibraryInstrumentationExtension testing = LibraryInstrumentationExtension.create();

  private final CqlSession session = mock(CqlSession.class, Answers.RETURNS_DEEP_STUBS);
  private final CqlSession traced =
      CassandraTelemetry.create(testing.getOpenTelemetry()).instrument(session);
  private final CompletableFuture<AsyncResultSet> secondPage = new CompletableFuture<>();

  @BeforeEach
  void configureSession() {
    when(session.getKeyspace()).thenReturn(Optional.empty());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void reactivePaging(boolean fail) {
    AsyncResultSet first = stubPagedQuery();
    AsyncResultSet second = page(2, 2);
    CompletableFuture<AsyncResultSet> thirdPage = new CompletableFuture<>();
    when(second.hasMorePages()).thenReturn(true);
    when(second.fetchNextPage()).thenReturn(thirdPage);

    ReactiveResultSet result = traced.executeReactive(QUERY);
    RecordingSubscriber<ExecutionInfo> metadata = new RecordingSubscriber<>();
    result.getExecutionInfos().subscribe(metadata);
    metadata.subscription.request(Long.MAX_VALUE);
    RecordingSubscriber<ReactiveRow> rows = new RecordingSubscriber<>();
    result.subscribe(rows);
    verifyNoInteractions(session);

    try (Scope ignored = Context.current().with(CONTEXT_KEY, "caller").makeCurrent()) {
      rows.subscription.request(Long.MAX_VALUE);
    }

    assertThat(rows.values).hasSize(1);
    assertThat(metadata.values).containsExactly(first.getExecutionInfo());
    assertNoTelemetry();

    RecordingSubscriber<ReactiveRow> rejected = new RecordingSubscriber<>();
    result.subscribe(rejected);
    assertThat(rejected.error).isInstanceOf(IllegalStateException.class);
    assertThat(testing.spans()).isEmpty();

    DriverTimeoutException failure = new DriverTimeoutException("third page timed out");
    try (Scope ignored = Context.current().with(CONTEXT_KEY, "completion thread").makeCurrent()) {
      secondPage.complete(second);
      if (fail) {
        thirdPage.completeExceptionally(failure);
        assertThat(metadata.values)
            .containsExactly(first.getExecutionInfo(), second.getExecutionInfo());
      } else {
        AsyncResultSet third = page(3, 4);
        thirdPage.complete(third);
        assertThat(metadata.values)
            .containsExactly(
                first.getExecutionInfo(), second.getExecutionInfo(), third.getExecutionInfo());
      }
      assertThat(Context.current().get(CONTEXT_KEY)).isEqualTo("completion thread");
    }

    assertThat(rows.terminalContext).isEqualTo("caller");
    rows.subscription.cancel();
    if (fail) {
      assertThat(rows.error).isSameAs(failure);
      assertThat(metadata.error).isSameAs(failure);
      assertThat(rows.values).hasSize(2);
      assertTelemetry(failure.getClass().getName(), StatusData.error(), 2, 3L);
    } else {
      assertThat(rows.complete).isTrue();
      assertThat(metadata.complete).isTrue();
      assertThat(rows.values).hasSize(3);
      assertTelemetry(null, StatusData.unset(), 3, 7L);
    }
  }

  @Test
  void telemetryWaitsForFinalRowDemand() {
    AsyncResultSet first = stubPagedQuery();
    AsyncResultSet last = page(2, 0);

    ReactiveResultSet result = traced.executeReactive(QUERY);
    RecordingSubscriber<ExecutionInfo> metadata = new RecordingSubscriber<>();
    result.getExecutionInfos().subscribe(metadata);
    metadata.subscription.request(Long.MAX_VALUE);
    RecordingSubscriber<ReactiveRow> rows = new RecordingSubscriber<>();
    result.subscribe(rows);
    try {
      rows.subscription.request(1);
      assertThat(rows.values).hasSize(1);

      secondPage.complete(last);
      assertThat(metadata.values)
          .containsExactly(first.getExecutionInfo(), last.getExecutionInfo());
      assertThat(metadata.complete).isTrue();
      assertThat(rows.values).hasSize(1);
      assertThat(rows.complete).isFalse();
      assertNoTelemetry();

      rows.subscription.request(1);
      assertThat(rows.values).hasSize(2);
      assertThat(rows.complete).isTrue();
      assertTelemetry(null, StatusData.unset(), 2, 1L);
    } finally {
      rows.subscription.cancel();
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void metadataErrorCancelsRowsWithoutMaskingPageFailure(boolean failFirstPage) {
    CompletableFuture<AsyncResultSet> failedPage;
    if (failFirstPage) {
      failedPage = new CompletableFuture<>();
      when(session.executeAsync(QUERY)).thenReturn(failedPage);
    } else {
      stubPagedQuery();
      failedPage = secondPage;
    }

    ReactiveResultSet result = traced.executeReactive(QUERY);
    RecordingSubscriber<ReactiveRow> rows = new RecordingSubscriber<>();
    RecordingSubscriber<ExecutionInfo> metadata =
        new RecordingSubscriber<ExecutionInfo>() {
          @Override
          public void onError(Throwable error) {
            super.onError(error);
            rows.subscription.cancel();
          }
        };
    result.getExecutionInfos().subscribe(metadata);
    metadata.subscription.request(Long.MAX_VALUE);
    result.subscribe(rows);
    rows.subscription.request(Long.MAX_VALUE);
    assertThat(testing.spans()).isEmpty();

    DriverTimeoutException failure = new DriverTimeoutException("page timed out");
    if (!failFirstPage) {
      failure.setExecutionInfo(executionInfo(3, 4));
    }
    failedPage.completeExceptionally(new CompletionException(failure));

    assertThat(metadata.error).isSameAs(failure);
    assertThat(rows.values).hasSize(failFirstPage ? 0 : 1);
    assertThat(rows.error).isNull();
    assertThat(rows.complete).isFalse();
    assertTelemetry(
        failure.getClass().getName(),
        StatusData.error(),
        failFirstPage ? null : 3,
        failFirstPage ? null : 5L);
  }

  @Test
  void cancellingAfterFirstPageEndsTheQuery() {
    stubPagedQuery();

    RecordingSubscriber<ReactiveRow> rows = new RecordingSubscriber<>();
    traced.executeReactive(QUERY).subscribe(rows);
    rows.subscription.request(Long.MAX_VALUE);
    assertThat(rows.values).hasSize(1);
    assertThat(testing.spans()).isEmpty();

    rows.subscription.cancel();
    rows.subscription.request(Long.MAX_VALUE);
    rows.subscription.cancel();
    secondPage.completeExceptionally(new DriverTimeoutException("timed out after cancellation"));
    assertThat(rows.complete).isFalse();
    assertThat(rows.error).isNull();
    assertTelemetry(null, StatusData.unset(), 1, 1L);
  }

  @Test
  void synchronousReactiveSubmissionFailureEndsTheQuery() {
    SimpleStatement statement = SimpleStatement.newInstance(QUERY);
    IllegalArgumentException failure = new IllegalArgumentException("missing profile");
    when(session.executeAsync(statement)).thenThrow(failure);

    RecordingSubscriber<ReactiveRow> rows = new RecordingSubscriber<>();
    traced.executeReactive(statement).subscribe(rows);
    rows.subscription.request(Long.MAX_VALUE);

    assertThat(rows.error).isSameAs(failure);
    assertTelemetry(failure.getClass().getName(), StatusData.error(), null, null);
  }

  private AsyncResultSet stubPagedQuery() {
    AsyncResultSet first = page(1, 1);
    when(first.hasMorePages()).thenReturn(true);
    when(first.fetchNextPage()).thenReturn(secondPage);
    when(first.getColumnDefinitions()).thenReturn(mock(ColumnDefinitions.class));
    when(session.executeAsync(QUERY)).thenReturn(CompletableFuture.completedFuture(first));
    return first;
  }

  private static AsyncResultSet page(int node, int speculativeExecutionCount) {
    AsyncResultSet page = mock(AsyncResultSet.class);
    ExecutionInfo info = executionInfo(node, speculativeExecutionCount);
    when(page.getExecutionInfo()).thenReturn(info);
    when(page.currentPage()).thenReturn(singletonList(mock(Row.class)));
    return page;
  }

  private static ExecutionInfo executionInfo(int node, int speculativeExecutionCount) {
    Node coordinator = mock(Node.class);
    when(coordinator.getDatacenter()).thenReturn("dc" + node);
    when(coordinator.getHostId()).thenReturn(new UUID(0, node));

    ExecutionInfo info = mock(ExecutionInfo.class);
    when(info.getRequest()).thenReturn(SimpleStatement.newInstance(QUERY));
    when(info.getCoordinator()).thenReturn(coordinator);
    when(info.getSpeculativeExecutionCount()).thenReturn(speculativeExecutionCount);
    CassandraNetworkPeer.setExecutionInfoPeer(
        info, new InetSocketAddress("127.0.0." + node, 9042 + node));
    return info;
  }

  private static void assertNoTelemetry() {
    assertThat(testing.spans()).isEmpty();
    assertThat(testing.metrics())
        .noneMatch(m -> m.getName().equals("db.client.operation.duration"));
  }

  private static void assertTelemetry(
      String errorType, StatusData status, Integer coordinator, Long speculativeExecutionCount) {
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("SELECT system.local")
                .hasKind(SpanKind.CLIENT)
                .hasStatus(status)
                .hasAttributesSatisfyingExactly(
                    equalTo(DB_SYSTEM_NAME, "cassandra"),
                    equalTo(DB_OPERATION_NAME, "SELECT"),
                    equalTo(DB_COLLECTION_NAME, "system.local"),
                    equalTo(DB_QUERY_SUMMARY, "SELECT system.local"),
                    equalTo(DB_QUERY_TEXT, QUERY),
                    equalTo(ERROR_TYPE, errorType),
                    equalTo(
                        NETWORK_PEER_ADDRESS,
                        coordinator == null ? null : "127.0.0." + coordinator),
                    equalTo(NETWORK_PEER_PORT, coordinator == null ? null : 9042L + coordinator),
                    equalTo(
                        CASSANDRA_COORDINATOR_DC, coordinator == null ? null : "dc" + coordinator),
                    equalTo(
                        CASSANDRA_COORDINATOR_ID,
                        coordinator == null ? null : new UUID(0, coordinator).toString()),
                    equalTo(CASSANDRA_QUERY_IDEMPOTENT, coordinator == null ? null : false),
                    equalTo(CASSANDRA_SPECULATIVE_EXECUTION_COUNT, speculativeExecutionCount))));
    assertThat(testing.metrics())
        .filteredOn(m -> m.getName().equals("db.client.operation.duration"))
        .singleElement()
        .satisfies(metric ->
            assertThat(metric)
                .hasHistogramPointsSatisfying(point ->
                    point.hasCount(1).hasAttributesSatisfying(equalTo(ERROR_TYPE, errorType))));
  }

  private static class RecordingSubscriber<T> implements Subscriber<T> {
    private final List<T> values = new ArrayList<>();
    private Subscription subscription;
    private Throwable error;
    private boolean complete;
    private String terminalContext;

    @Override
    public void onSubscribe(Subscription subscription) {
      this.subscription = subscription;
    }

    @Override
    public void onNext(T value) {
      values.add(value);
    }

    @Override
    public void onError(Throwable error) {
      this.error = error;
      terminalContext = Context.current().get(CONTEXT_KEY);
    }

    @Override
    public void onComplete() {
      complete = true;
      terminalContext = Context.current().get(CONTEXT_KEY);
    }
  }
}
