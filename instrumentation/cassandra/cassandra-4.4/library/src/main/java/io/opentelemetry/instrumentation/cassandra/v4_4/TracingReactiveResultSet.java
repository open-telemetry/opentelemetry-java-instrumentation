/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.cassandra.v4_4;

import static io.opentelemetry.instrumentation.cassandra.v4_4.CassandraAttributesExtractor.REACTIVE_SPECULATIVE_EXECUTION_COUNT;
import static io.opentelemetry.instrumentation.cassandra.v4_4.TracingCqlSession.getExecutionInfo;
import static io.opentelemetry.instrumentation.cassandra.v4_4.TracingCqlSession.wrap;
import static java.util.Objects.requireNonNull;

import com.datastax.dse.driver.api.core.cql.reactive.ReactiveRow;
import com.datastax.dse.driver.internal.core.cql.reactive.DefaultReactiveResultSet;
import com.datastax.dse.driver.internal.core.cql.reactive.ReactiveResultSetSubscription;
import com.datastax.oss.driver.api.core.cql.AsyncResultSet;
import com.datastax.oss.driver.api.core.cql.ColumnDefinitions;
import com.datastax.oss.driver.api.core.cql.ExecutionInfo;
import com.datastax.oss.driver.api.core.cql.Row;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import org.reactivestreams.Subscriber;
import org.reactivestreams.Subscription;

final class TracingReactiveResultSet extends DefaultReactiveResultSet {
  private final ReactiveQuery query;

  TracingReactiveResultSet(
      Instrumenter<CassandraRequest, ExecutionInfo> instrumenter,
      Supplier<CassandraRequest> requestSupplier,
      Supplier<CompletionStage<AsyncResultSet>> submit) {
    this(new ReactiveQuery(instrumenter, requestSupplier, submit));
  }

  private TracingReactiveResultSet(ReactiveQuery query) {
    super(query::fetchFirstPage);
    this.query = query;
  }

  @Override
  public void subscribe(Subscriber<? super ReactiveRow> subscriber) {
    requireNonNull(subscriber, "Subscriber cannot be null");
    super.subscribe(
        new Subscriber<ReactiveRow>() {
          @Nullable private TracingSubscription tracingSubscription;

          @Override
          public void onSubscribe(Subscription subscription) {
            // A rejected subscriber receives the driver's empty subscription and owns no query.
            if (!(subscription instanceof ReactiveResultSetSubscription)) {
              subscriber.onSubscribe(subscription);
              return;
            }
            TracingSubscription tracing = new TracingSubscription(subscription, query);
            tracingSubscription = tracing;
            subscriber.onSubscribe(tracing);
          }

          @Override
          public void onNext(ReactiveRow row) {
            try (Scope ignored = query.makeParentCurrent()) {
              subscriber.onNext(row);
            }
          }

          @Override
          public void onError(Throwable error) {
            if (tracingSubscription == null) {
              subscriber.onError(error);
              return;
            }
            try (Scope ignored = query.makeParentCurrent()) {
              tracingSubscription.detach();
              query.end(error);
              subscriber.onError(error);
            }
          }

          @Override
          public void onComplete() {
            try (Scope ignored = query.makeParentCurrent()) {
              if (tracingSubscription != null) {
                tracingSubscription.detach();
              }
              query.end(null);
              subscriber.onComplete();
            }
          }
        });
  }

  private static final class TracingSubscription implements Subscription {
    @Nullable private volatile SubscriptionState state;

    private TracingSubscription(Subscription delegate, ReactiveQuery query) {
      state = new SubscriptionState(delegate, query);
    }

    @Override
    public void request(long n) {
      SubscriptionState current = state;
      if (current != null) {
        current.delegate.request(n);
      }
    }

    @Override
    public void cancel() {
      SubscriptionState current = detach();
      if (current != null) {
        current.delegate.cancel();
        current.query.end(null);
      }
    }

    @Nullable
    private synchronized SubscriptionState detach() {
      SubscriptionState current = state;
      state = null;
      return current;
    }
  }

  private static final class SubscriptionState {
    private final Subscription delegate;
    private final ReactiveQuery query;

    private SubscriptionState(Subscription delegate, ReactiveQuery query) {
      this.delegate = delegate;
      this.query = query;
    }
  }

  private static final class ReactiveQuery {
    private final Instrumenter<CassandraRequest, ExecutionInfo> instrumenter;
    private final Supplier<CassandraRequest> requestSupplier;
    private final Supplier<CompletionStage<AsyncResultSet>> submit;
    @Nullable private volatile ReactiveOperation operation;
    private boolean ended;

    private ReactiveQuery(
        Instrumenter<CassandraRequest, ExecutionInfo> instrumenter,
        Supplier<CassandraRequest> requestSupplier,
        Supplier<CompletionStage<AsyncResultSet>> submit) {
      this.instrumenter = instrumenter;
      this.requestSupplier = requestSupplier;
      this.submit = submit;
    }

    private CompletionStage<AsyncResultSet> fetchFirstPage() {
      Context parent = Context.current();
      CassandraRequest request = requestSupplier.get();
      Context context = instrumenter.start(parent, request);
      ReactiveOperation current = new ReactiveOperation(instrumenter, parent, context, request);
      if (!setOperation(current)) {
        // Cancellation can win before the driver invokes the first-page callback.
        current.end(null);
      }

      CompletionStage<AsyncResultSet> stage;
      try (Scope ignored = context.makeCurrent()) {
        stage = submit.get();
      } catch (Throwable t) {
        end(t);
        throw t;
      }
      return wrap(current.trackPage(stage), parent);
    }

    private synchronized boolean setOperation(ReactiveOperation current) {
      if (ended) {
        return false;
      }
      operation = current;
      return true;
    }

    private void end(@Nullable Throwable error) {
      ReactiveOperation current;
      synchronized (this) {
        ended = true;
        current = operation;
        operation = null;
      }
      if (current != null) {
        current.end(error);
      }
    }

    private Scope makeParentCurrent() {
      ReactiveOperation current = operation;
      return current == null ? Scope.noop() : current.parent.makeCurrent();
    }
  }

  private static final class ReactiveOperation {
    private final Instrumenter<CassandraRequest, ExecutionInfo> instrumenter;
    private final Context parent;
    private final Context context;
    private final CassandraRequest request;
    @Nullable private volatile PageTelemetry latestPage;
    @Nullable private volatile Throwable pageError;

    private ReactiveOperation(
        Instrumenter<CassandraRequest, ExecutionInfo> instrumenter,
        Context parent,
        Context context,
        CassandraRequest request) {
      this.instrumenter = instrumenter;
      this.parent = parent;
      this.context = context;
      this.request = request;
    }

    private CompletionStage<AsyncResultSet> trackPage(CompletionStage<AsyncResultSet> stage) {
      return stage
          .whenComplete((result, error) -> {
            if (error != null) {
              recordPageError(error);
            }
          })
          .thenApply(result -> {
            // The driver fetches pages sequentially, but cancellation can read this snapshot.
            PageTelemetry previous = latestPage;
            ExecutionInfo info = result.getExecutionInfo();
            long count = previous == null ? 0 : previous.speculativeExecutionCount;
            latestPage = new PageTelemetry(info, count + info.getSpeculativeExecutionCount());
            return result.hasMorePages() ? new TracingPage(result, this) : result;
          });
    }

    private void recordPageError(Throwable error) {
      // The driver notifies metadata subscribers before rows, and they can cancel the row stream.
      pageError = error instanceof CompletionException ? error.getCause() : error;
    }

    private void end(@Nullable Throwable error) {
      Throwable failure = error == null ? pageError : error;
      ExecutionInfo failureInfo = getExecutionInfo(failure);
      PageTelemetry page = latestPage;
      if (page == null) {
        instrumenter.end(context, request, failureInfo, failure);
        return;
      }

      long count = page.speculativeExecutionCount;
      if (failureInfo != null && failureInfo != page.executionInfo) {
        count += failureInfo.getSpeculativeExecutionCount();
      }
      instrumenter.end(
          context.with(REACTIVE_SPECULATIVE_EXECUTION_COUNT, count),
          request,
          failureInfo == null ? page.executionInfo : failureInfo,
          failure);
    }
  }

  private static final class PageTelemetry {
    private final ExecutionInfo executionInfo;
    private final long speculativeExecutionCount;

    private PageTelemetry(ExecutionInfo executionInfo, long speculativeExecutionCount) {
      this.executionInfo = executionInfo;
      this.speculativeExecutionCount = speculativeExecutionCount;
    }
  }

  private static final class TracingPage implements AsyncResultSet {
    private final AsyncResultSet delegate;
    private final ReactiveOperation operation;

    private TracingPage(AsyncResultSet delegate, ReactiveOperation operation) {
      this.delegate = delegate;
      this.operation = operation;
    }

    @Override
    public ColumnDefinitions getColumnDefinitions() {
      return delegate.getColumnDefinitions();
    }

    @Override
    public ExecutionInfo getExecutionInfo() {
      return delegate.getExecutionInfo();
    }

    @Override
    public int remaining() {
      return delegate.remaining();
    }

    @Override
    public Iterable<Row> currentPage() {
      return delegate.currentPage();
    }

    @Override
    public boolean hasMorePages() {
      return delegate.hasMorePages();
    }

    @Override
    public CompletionStage<AsyncResultSet> fetchNextPage() {
      CompletionStage<AsyncResultSet> stage;
      try {
        stage = delegate.fetchNextPage();
      } catch (RuntimeException e) {
        operation.recordPageError(e);
        throw e;
      }
      return operation.trackPage(stage);
    }

    @Override
    public boolean wasApplied() {
      return delegate.wasApplied();
    }
  }
}
