/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.hbase.client.common.v1_0;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;
import javax.annotation.Nullable;
import org.apache.hadoop.hbase.TableName;

public class HbaseClientState {

  private static final ThreadLocal<TableName> currentTableName = new ThreadLocal<>();
  private static final ScopedThreadValue<RequestAndContext> currentRequestAndContext =
      new ScopedThreadValue<>();
  private static final RpcScope CLEAR_REQUEST = new RpcScope(null);

  public static void setTableName(TableName tableName) {
    currentTableName.set(tableName);
  }

  @Nullable
  public static TableName getTableName() {
    return currentTableName.get();
  }

  public static void resetTableName() {
    currentTableName.remove();
  }

  @Nullable
  public static RequestAndContext getRequestAndContext() {
    return currentRequestAndContext.get();
  }

  @Nullable
  public static RpcScope startRpc(
      Instrumenter<HbaseRequest, Void> instrumenter, HbaseRequest request) {
    Context parent = Context.current();
    if (!instrumenter.shouldStart(parent, request)) {
      // The nested Call must not pick up an enclosing request during an inline callback.
      RequestAndContext previous = currentRequestAndContext.set(null);
      return previous == null ? null : new RpcScope(previous);
    }

    Context context = instrumenter.start(parent, request);
    RequestAndContext previous =
        currentRequestAndContext.set(
            RequestAndContext.create(request, context.makeCurrent(), context));
    return previous == null ? CLEAR_REQUEST : new RpcScope(previous);
  }

  public static void endRpc(
      Instrumenter<HbaseRequest, Void> instrumenter,
      @Nullable RpcScope scope,
      @Nullable Throwable throwable) {
    if (scope == null) {
      return;
    }
    RequestAndContext requestAndContext = currentRequestAndContext.get();
    currentRequestAndContext.restore(scope.previous);
    if (requestAndContext != null) {
      requestAndContext.getScope().close();
      if (throwable != null) {
        instrumenter.end(
            requestAndContext.getContext(), requestAndContext.getRequest(), null, throwable);
      }
    }
  }

  public static final class RpcScope {
    @Nullable private final RequestAndContext previous;

    private RpcScope(@Nullable RequestAndContext previous) {
      this.previous = previous;
    }
  }

  private HbaseClientState() {}
}
