/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc.internal;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import java.sql.ResultSet;
import java.sql.SQLException;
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
  private final ResultSetSpans connectionSpans;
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
      ResultSetSpans connectionSpans) {
    this.instrumenter = instrumenter;
    this.context = context;
    this.request = request;
    this.resultSet = resultSet;
    this.connectionSpans = connectionSpans;
    // a concurrent abort() can end the spans of the connection after the query returns and before
    // this span is added
    if (!connectionSpans.add(this)) {
      end(null);
    }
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
  static void endOnConnectionClose(@Nullable ResultSetSpans spans, @Nullable Throwable closeError) {
    if (spans == null) {
      return;
    }
    if (closeError == null) {
      spans.setConnectionClosed();
    }
    for (ResultSetSpan span : spans.toList()) {
      if (closeError == null) {
        span.end(null);
      } else {
        span.endIfResultSetClosed(closeError);
      }
    }
  }

  // a commit or rollback can close result sets, depending on the driver and their holdability
  static void endOnTransactionEnd(@Nullable ResultSetSpans spans) {
    if (spans == null) {
      return;
    }
    for (ResultSetSpan span : spans.toList()) {
      span.endIfResultSetClosed(null);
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
