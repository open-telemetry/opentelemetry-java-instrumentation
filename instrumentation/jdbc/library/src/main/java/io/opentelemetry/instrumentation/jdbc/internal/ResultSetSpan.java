/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc.internal;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.internal.cache.weaklockfree.WeakConcurrentMap;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nullable;

/**
 * The span of a query that ends when its result set is closed, so that it can record the number of
 * rows advanced with {@code next()}. JDBC also closes a result set when its statement or connection
 * is closed, or when the statement is executed again or moves to its next result, and a call to
 * {@code commit()}, {@code rollback()} or {@code setAutoCommit()} can close it, so the span is
 * ended then too.
 */
final class ResultSetSpan {

  private final Instrumenter<DbRequest, Long> instrumenter;
  private final WeakConcurrentMap<ResultSetSpan, Boolean> connectionSpans;
  private final AtomicBoolean ended = new AtomicBoolean();
  // cleared when the span ends, because the statement keeps this object until it is executed again
  // or closed
  @Nullable private Context context;
  @Nullable private DbRequest request;
  @Nullable private ResultSet resultSet;
  private long returnedRows;
  @Nullable private Throwable error;

  /**
   * @param connectionSpans the spans that end when the connection is closed; it holds this span
   *     weakly until it ends, so that the span is garbage collected with an unclosed statement
   */
  ResultSetSpan(
      Instrumenter<DbRequest, Long> instrumenter,
      Context context,
      DbRequest request,
      ResultSet resultSet,
      WeakConcurrentMap<ResultSetSpan, Boolean> connectionSpans) {
    this.instrumenter = instrumenter;
    this.context = context;
    this.request = request;
    this.resultSet = resultSet;
    this.connectionSpans = connectionSpans;
    connectionSpans.put(this, true);
  }

  void onNext(boolean hasRow, @Nullable Throwable throwable) {
    if (ended.get()) {
      return;
    }
    if (throwable != null) {
      if (error == null) {
        error = throwable;
      }
    } else if (hasRow) {
      returnedRows++;
    }
  }

  // closing a connection closes its result sets, but a driver can refuse to close it, as Derby does
  // while a transaction is active
  static void endOnConnectionClose(
      @Nullable WeakConcurrentMap<ResultSetSpan, Boolean> spans, @Nullable Throwable closeError) {
    if (spans == null) {
      return;
    }
    for (Map.Entry<ResultSetSpan, Boolean> entry : spans) {
      if (closeError == null) {
        entry.getKey().end(null);
      } else {
        entry.getKey().endIfResultSetClosed(closeError);
      }
    }
  }

  // a commit or rollback can close result sets, depending on the driver and their holdability
  static void endOnTransactionEnd(@Nullable WeakConcurrentMap<ResultSetSpan, Boolean> spans) {
    if (spans == null) {
      return;
    }
    for (Map.Entry<ResultSetSpan, Boolean> entry : spans) {
      entry.getKey().endIfResultSetClosed(null);
    }
  }

  private void endIfResultSetClosed(@Nullable Throwable closeError) {
    ResultSet resultSet = this.resultSet;
    if (resultSet == null) {
      return;
    }
    try {
      if (!resultSet.isClosed()) {
        return;
      }
    } catch (SQLException | AbstractMethodError ignored) {
      // isClosed() is from JDBC 4.0; the span then ends when the result set, its statement or its
      // connection is closed
      return;
    }
    end(closeError);
  }

  void end(@Nullable Throwable closeError) {
    if (ended.compareAndSet(false, true)) {
      connectionSpans.remove(this);
      instrumenter.end(context, request, returnedRows, error != null ? error : closeError);
      context = null;
      request = null;
      resultSet = null;
      error = null;
    }
  }
}
