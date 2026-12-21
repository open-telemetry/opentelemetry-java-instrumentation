/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc.internal;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.internal.cache.weaklockfree.WeakConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nullable;

/**
 * The span of a query that ends when its result set is closed, so that it can record the number of
 * rows advanced with {@code next()}. JDBC also closes a result set when its statement or connection
 * is closed, or when the statement is executed again or moves to its next result, so the span is
 * ended then too.
 */
final class ResultSetSpan {

  private final Instrumenter<DbRequest, Long> instrumenter;
  private final Context context;
  private final DbRequest request;
  private final WeakConcurrentMap<ResultSetSpan, Boolean> connectionSpans;
  private final AtomicBoolean ended = new AtomicBoolean();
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
      WeakConcurrentMap<ResultSetSpan, Boolean> connectionSpans) {
    this.instrumenter = instrumenter;
    this.context = context;
    this.request = request;
    this.connectionSpans = connectionSpans;
    connectionSpans.put(this, true);
  }

  void onNext(boolean hasRow, @Nullable Throwable throwable) {
    if (throwable != null) {
      if (error == null) {
        error = throwable;
      }
    } else if (hasRow) {
      returnedRows++;
    }
  }

  void end() {
    if (ended.compareAndSet(false, true)) {
      connectionSpans.remove(this);
      instrumenter.end(context, request, returnedRows, error);
    }
  }
}
