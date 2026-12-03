/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.cassandra.v3_0;

import static io.opentelemetry.javaagent.instrumentation.cassandra.v3_0.CassandraSingletons.instrumenter;

import com.datastax.driver.core.CloseFuture;
import com.datastax.driver.core.Cluster;
import com.datastax.driver.core.PreparedStatement;
import com.datastax.driver.core.RegularStatement;
import com.datastax.driver.core.ResultSet;
import com.datastax.driver.core.ResultSetFuture;
import com.datastax.driver.core.Session;
import com.datastax.driver.core.Statement;
import com.google.common.base.Function;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.incubator.semconv.net.internal.ServerTarget;
import java.util.Map;
import javax.annotation.Nullable;

public class TracingSession implements Session {

  private final Session session;
  @Nullable private final ServerTarget serverTarget;

  public TracingSession(Session session) {
    this(session, CassandraServerTarget.get(session.getCluster()));
  }

  private TracingSession(Session session, @Nullable ServerTarget serverTarget) {
    this.session = session;
    this.serverTarget = serverTarget;
  }

  @Override
  public String getLoggedKeyspace() {
    return session.getLoggedKeyspace();
  }

  @Override
  public Session init() {
    return new TracingSession(session.init(), serverTarget);
  }

  @Override
  public ListenableFuture<Session> initAsync() {
    return Futures.transform(
        session.initAsync(),
        (Function<Session, Session>)
            initializedSession -> new TracingSession(initializedSession, serverTarget),
        Runnable::run);
  }

  @Override
  public ResultSet execute(String query) {
    CassandraRequest request = CassandraRequest.create(session, query, serverTarget);
    Context context = instrumenter().start(Context.current(), request);
    ResultSet resultSet;
    try (Scope ignored = context.makeCurrent()) {
      resultSet = session.execute(query);
    } catch (Throwable t) {
      instrumenter().end(context, request, CassandraResponse.create(t), t);
      throw t;
    }
    instrumenter()
        .end(context, request, CassandraResponse.create(resultSet.getExecutionInfo()), null);
    return resultSet;
  }

  @Override
  public ResultSet execute(String query, Object... values) {
    CassandraRequest request =
        CassandraRequest.create(session, query, values.length > 0, serverTarget);
    Context context = instrumenter().start(Context.current(), request);
    ResultSet resultSet;
    try (Scope ignored = context.makeCurrent()) {
      resultSet = session.execute(query, values);
    } catch (Throwable t) {
      instrumenter().end(context, request, CassandraResponse.create(t), t);
      throw t;
    }
    instrumenter()
        .end(context, request, CassandraResponse.create(resultSet.getExecutionInfo()), null);
    return resultSet;
  }

  @Override
  public ResultSet execute(String query, Map<String, Object> values) {
    CassandraRequest request =
        CassandraRequest.create(session, query, !values.isEmpty(), serverTarget);
    Context context = instrumenter().start(Context.current(), request);
    ResultSet resultSet;
    try (Scope ignored = context.makeCurrent()) {
      resultSet = session.execute(query, values);
    } catch (Throwable t) {
      instrumenter().end(context, request, CassandraResponse.create(t), t);
      throw t;
    }
    instrumenter()
        .end(context, request, CassandraResponse.create(resultSet.getExecutionInfo()), null);
    return resultSet;
  }

  @Override
  public ResultSet execute(Statement statement) {
    CassandraRequest request = CassandraRequest.create(session, statement, serverTarget);
    Context context = instrumenter().start(Context.current(), request);
    ResultSet resultSet;
    try (Scope ignored = context.makeCurrent()) {
      resultSet = session.execute(statement);
    } catch (Throwable t) {
      instrumenter().end(context, request, CassandraResponse.create(t), t);
      throw t;
    }
    instrumenter()
        .end(context, request, CassandraResponse.create(resultSet.getExecutionInfo()), null);
    return resultSet;
  }

  @Override
  public ResultSetFuture executeAsync(String query) {
    CassandraRequest request = CassandraRequest.create(session, query, serverTarget);
    Context context = instrumenter().start(Context.current(), request);
    try {
      ResultSetFuture future;
      try (Scope ignored = context.makeCurrent()) {
        future = session.executeAsync(query);
      }
      addCallbackToEndSpan(future, context, request);
      return future;
    } catch (Throwable t) {
      instrumenter().end(context, request, CassandraResponse.create(t), t);
      throw t;
    }
  }

  @Override
  public ResultSetFuture executeAsync(String query, Object... values) {
    CassandraRequest request =
        CassandraRequest.create(session, query, values.length > 0, serverTarget);
    Context context = instrumenter().start(Context.current(), request);
    try {
      ResultSetFuture future;
      try (Scope ignored = context.makeCurrent()) {
        future = session.executeAsync(query, values);
      }
      addCallbackToEndSpan(future, context, request);
      return future;
    } catch (Throwable t) {
      instrumenter().end(context, request, CassandraResponse.create(t), t);
      throw t;
    }
  }

  @Override
  public ResultSetFuture executeAsync(String query, Map<String, Object> values) {
    CassandraRequest request =
        CassandraRequest.create(session, query, !values.isEmpty(), serverTarget);
    Context context = instrumenter().start(Context.current(), request);
    try {
      ResultSetFuture future;
      try (Scope ignored = context.makeCurrent()) {
        future = session.executeAsync(query, values);
      }
      addCallbackToEndSpan(future, context, request);
      return future;
    } catch (Throwable t) {
      instrumenter().end(context, request, CassandraResponse.create(t), t);
      throw t;
    }
  }

  @Override
  public ResultSetFuture executeAsync(Statement statement) {
    CassandraRequest request = CassandraRequest.create(session, statement, serverTarget);
    Context context = instrumenter().start(Context.current(), request);
    try {
      ResultSetFuture future;
      try (Scope ignored = context.makeCurrent()) {
        future = session.executeAsync(statement);
      }
      addCallbackToEndSpan(future, context, request);
      return future;
    } catch (Throwable t) {
      instrumenter().end(context, request, CassandraResponse.create(t), t);
      throw t;
    }
  }

  @Override
  public PreparedStatement prepare(String query) {
    return session.prepare(query);
  }

  @Override
  public PreparedStatement prepare(RegularStatement statement) {
    return session.prepare(statement);
  }

  @Override
  public ListenableFuture<PreparedStatement> prepareAsync(String query) {
    return session.prepareAsync(query);
  }

  @Override
  public ListenableFuture<PreparedStatement> prepareAsync(RegularStatement statement) {
    return session.prepareAsync(statement);
  }

  @Override
  public CloseFuture closeAsync() {
    return session.closeAsync();
  }

  @Override
  public void close() {
    session.close();
  }

  @Override
  public boolean isClosed() {
    return session.isClosed();
  }

  @Override
  public Cluster getCluster() {
    return session.getCluster();
  }

  @Override
  public State getState() {
    return session.getState();
  }

  private static void addCallbackToEndSpan(
      ResultSetFuture future, Context context, CassandraRequest request) {
    Futures.addCallback(
        future,
        new FutureCallback<ResultSet>() {
          @Override
          public void onSuccess(ResultSet resultSet) {
            instrumenter()
                .end(
                    context, request, CassandraResponse.create(resultSet.getExecutionInfo()), null);
          }

          @Override
          public void onFailure(Throwable t) {
            instrumenter().end(context, request, CassandraResponse.create(t), t);
          }
        },
        Runnable::run);
  }
}
