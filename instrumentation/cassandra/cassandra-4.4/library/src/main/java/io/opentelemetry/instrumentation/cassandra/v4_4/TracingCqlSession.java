/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.cassandra.v4_4;

import static java.util.Arrays.asList;
import static java.util.Objects.requireNonNull;

import com.datastax.dse.driver.api.core.cql.reactive.ReactiveResultSet;
import com.datastax.dse.driver.api.core.cql.reactive.ReactiveRow;
import com.datastax.dse.driver.internal.core.cql.reactive.DefaultReactiveResultSet;
import com.datastax.dse.driver.internal.core.cql.reactive.ReactiveResultSetSubscription;
import com.datastax.oss.driver.api.core.CqlSession;
import com.datastax.oss.driver.api.core.DriverException;
import com.datastax.oss.driver.api.core.cql.AsyncResultSet;
import com.datastax.oss.driver.api.core.cql.ColumnDefinitions;
import com.datastax.oss.driver.api.core.cql.ExecutionInfo;
import com.datastax.oss.driver.api.core.cql.ResultSet;
import com.datastax.oss.driver.api.core.cql.Row;
import com.datastax.oss.driver.api.core.cql.Statement;
import com.datastax.oss.driver.api.core.metadata.EndPoint;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.incubator.semconv.net.internal.ServerTarget;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import org.reactivestreams.Subscriber;
import org.reactivestreams.Subscription;

final class TracingCqlSession {
  private final Instrumenter<CassandraRequest, ExecutionInfo> instrumenter;

  TracingCqlSession(Instrumenter<CassandraRequest, ExecutionInfo> instrumenter) {
    this.instrumenter = instrumenter;
  }

  CqlSession wrapSession(CqlSession session) {
    return wrapSession(session, (ServerTarget) null);
  }

  CqlSession wrapSession(CqlSession session, Set<EndPoint> programmaticContactPoints) {
    // The driver configuration can be reloaded, so read the configured target once here and keep
    // that snapshot for the life of the session.
    ServerTarget serverTarget = CassandraServerTarget.of(session, programmaticContactPoints);
    return wrapSession(session, serverTarget);
  }

  CqlSession wrapSession(CqlSession session, Collection<InetSocketAddress> contactPoints) {
    ServerTarget serverTarget = CassandraServerTarget.ofAddresses(contactPoints);
    return wrapSession(session, serverTarget);
  }

  private CqlSession wrapSession(CqlSession session, @Nullable ServerTarget serverTarget) {
    List<Class<?>> interfaces = new ArrayList<>();
    Class<?> clazz = session.getClass();
    while (clazz != Object.class) {
      interfaces.addAll(asList(clazz.getInterfaces()));
      clazz = clazz.getSuperclass();
    }
    return (CqlSession)
        Proxy.newProxyInstance(
            session.getClass().getClassLoader(),
            interfaces.toArray(new Class<?>[0]),
            (proxy, method, args) -> {
              if ("execute".equals(method.getName()) && method.getParameterCount() == 1) {
                if (method.getParameterTypes()[0] == String.class) {
                  String query = (String) args[0];
                  return execute(session, serverTarget, query);
                }
                if (method.getParameterTypes()[0] == Statement.class) {
                  Statement<?> statement = (Statement<?>) args[0];
                  return execute(session, serverTarget, statement);
                }
              } else if ("executeAsync".equals(method.getName())
                  && method.getParameterCount() == 1) {
                if (method.getParameterTypes()[0] == String.class) {
                  String query = (String) args[0];
                  return executeAsync(session, serverTarget, query);
                }
                if (method.getParameterTypes()[0] == Statement.class) {
                  Statement<?> statement = (Statement<?>) args[0];
                  return executeAsync(session, serverTarget, statement);
                }
              } else if ("executeReactive".equals(method.getName())
                  && method.getParameterCount() == 1) {
                if (method.getParameterTypes()[0] == String.class) {
                  String query = (String) args[0];
                  return executeReactive(session, serverTarget, query);
                }
                if (method.getParameterTypes()[0] == Statement.class) {
                  Statement<?> statement = (Statement<?>) args[0];
                  return executeReactive(session, serverTarget, statement);
                }
              }

              return method.invoke(session, args);
            });
  }

  private ResultSet execute(CqlSession session, @Nullable ServerTarget serverTarget, String query) {
    CassandraRequest request = CassandraRequest.create(session, serverTarget, query);
    Context context = instrumenter.start(Context.current(), request);
    ResultSet resultSet;
    try (Scope ignored = context.makeCurrent()) {
      resultSet = session.execute(query);
    } catch (Throwable t) {
      instrumenter.end(context, request, getExecutionInfo(t), t);
      throw t;
    }
    instrumenter.end(context, request, resultSet.getExecutionInfo(), null);
    return resultSet;
  }

  private ResultSet execute(
      CqlSession session, @Nullable ServerTarget serverTarget, Statement<?> statement) {
    CassandraRequest request = CassandraRequest.create(session, serverTarget, statement);
    Context context = instrumenter.start(Context.current(), request);
    ResultSet resultSet;
    try (Scope ignored = context.makeCurrent()) {
      resultSet = session.execute(statement);
    } catch (Throwable t) {
      instrumenter.end(context, request, getExecutionInfo(t), t);
      throw t;
    }
    instrumenter.end(context, request, resultSet.getExecutionInfo(), null);
    return resultSet;
  }

  private CompletionStage<AsyncResultSet> executeAsync(
      CqlSession session, @Nullable ServerTarget serverTarget, Statement<?> statement) {
    CassandraRequest request = CassandraRequest.create(session, serverTarget, statement);
    return executeAsync(request, () -> session.executeAsync(statement));
  }

  private CompletionStage<AsyncResultSet> executeAsync(
      CqlSession session, @Nullable ServerTarget serverTarget, String query) {
    CassandraRequest request = CassandraRequest.create(session, serverTarget, query);
    return executeAsync(request, () -> session.executeAsync(query));
  }

  private CompletionStage<AsyncResultSet> executeAsync(
      CassandraRequest request, Supplier<CompletionStage<AsyncResultSet>> query) {
    Context parentContext = Context.current();
    Context context = instrumenter.start(parentContext, request);
    CompletionStage<AsyncResultSet> stage;
    try (Scope ignored = context.makeCurrent()) {
      stage = query.get();
    } catch (Throwable t) {
      instrumenter.end(context, request, getExecutionInfo(t), t);
      throw t;
    }
    return wrap(
        stage.whenComplete((asyncResultSet, throwable) ->
            instrumenter.end(
                context, request, getExecutionInfo(asyncResultSet, throwable), throwable)),
        parentContext);
  }

  private ReactiveResultSet executeReactive(
      CqlSession session, @Nullable ServerTarget serverTarget, String query) {
    return new TracingReactiveResultSet(
        new ReactiveQuery(
            () -> CassandraRequest.create(session, serverTarget, query),
            () -> session.executeAsync(query)));
  }

  private ReactiveResultSet executeReactive(
      CqlSession session, @Nullable ServerTarget serverTarget, Statement<?> statement) {
    return new TracingReactiveResultSet(
        new ReactiveQuery(
            () -> CassandraRequest.create(session, serverTarget, statement),
            () -> session.executeAsync(statement)));
  }

  private static <T> CompletableFuture<T> wrap(CompletionStage<T> future, Context context) {
    CompletableFuture<T> result = new CompletableFuture<>();
    future.whenComplete((T value, Throwable throwable) -> {
      try (Scope ignored = context.makeCurrent()) {
        if (throwable != null) {
          result.completeExceptionally(throwable);
        } else {
          result.complete(value);
        }
      }
    });

    return result;
  }

  @Nullable
  private static ExecutionInfo getExecutionInfo(
      @Nullable AsyncResultSet asyncResultSet, @Nullable Throwable throwable) {
    if (asyncResultSet != null) {
      return asyncResultSet.getExecutionInfo();
    } else {
      return getExecutionInfo(throwable);
    }
  }

  @Nullable
  private static ExecutionInfo getExecutionInfo(@Nullable Throwable throwable) {
    if (throwable instanceof DriverException) {
      return ((DriverException) throwable).getExecutionInfo();
    } else if (throwable != null && throwable.getCause() instanceof DriverException) {
      // TODO (trask) find out if this is needed and if so add comment explaining
      return ((DriverException) throwable.getCause()).getExecutionInfo();
    } else {
      return null;
    }
  }

  private static final class TracingReactiveResultSet extends DefaultReactiveResultSet {
    private final ReactiveQuery query;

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

  private final class ReactiveQuery {
    private final Supplier<CassandraRequest> requestSupplier;
    private final Supplier<CompletionStage<AsyncResultSet>> submit;
    @Nullable private volatile ReactiveOperation operation;
    private boolean ended;

    private ReactiveQuery(
        Supplier<CassandraRequest> requestSupplier,
        Supplier<CompletionStage<AsyncResultSet>> submit) {
      this.requestSupplier = requestSupplier;
      this.submit = submit;
    }

    private CompletionStage<AsyncResultSet> fetchFirstPage() {
      Context parent = Context.current();
      CassandraRequest request = requestSupplier.get();
      Context context = instrumenter.start(parent, request);
      ReactiveOperation current = new ReactiveOperation(parent, context, request);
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
      return wrap(current.trackPage(stage, true), parent);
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

  private final class ReactiveOperation {
    private final Context parent;
    private final Context context;
    private final CassandraRequest request;
    @Nullable private volatile ExecutionInfo firstPage;
    @Nullable private volatile Throwable pageError;

    private ReactiveOperation(Context parent, Context context, CassandraRequest request) {
      this.parent = parent;
      this.context = context;
      this.request = request;
    }

    private CompletionStage<AsyncResultSet> trackPage(
        CompletionStage<AsyncResultSet> stage, boolean first) {
      return stage.handle((result, error) -> {
        if (error != null) {
          recordPageError(error);
          throw error instanceof CompletionException
              ? (CompletionException) error
              : new CompletionException(error);
        }
        if (first) {
          firstPage = result.getExecutionInfo();
        }
        return new TracingPage(result, this);
      });
    }

    private void recordPageError(Throwable error) {
      // The driver notifies metadata subscribers before rows, and they can cancel the row stream.
      pageError = error instanceof CompletionException ? error.getCause() : error;
    }

    private void end(@Nullable Throwable error) {
      Throwable failure = error == null ? pageError : error;
      ExecutionInfo failureInfo = getExecutionInfo(failure);
      instrumenter.end(context, request, failureInfo == null ? firstPage : failureInfo, failure);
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
      return operation.trackPage(stage, false);
    }

    @Override
    public boolean wasApplied() {
      return delegate.wasApplied();
    }
  }
}
