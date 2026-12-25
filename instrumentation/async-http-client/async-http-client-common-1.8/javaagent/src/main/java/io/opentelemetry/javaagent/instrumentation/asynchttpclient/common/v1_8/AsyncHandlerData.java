/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.common.v1_8;

import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.common.v1_8.VirtualFieldHelper.ASYNC_HANDLER_DATA;

import com.ning.http.client.AsyncHandler;
import com.ning.http.client.Request;
import com.ning.http.client.Response;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import java.util.concurrent.atomic.AtomicReference;
import javax.annotation.Nullable;

public final class AsyncHandlerData {

  private final Context parentContext;
  private final Context context;
  private final Request request;
  private final Instrumenter<Request, Response> instrumenter;

  private AsyncHandlerData(
      Context parentContext,
      Context context,
      Request request,
      Instrumenter<Request, Response> instrumenter) {
    this.parentContext = parentContext;
    this.context = context;
    this.request = request;
    this.instrumenter = instrumenter;
  }

  Context end(@Nullable Response response, @Nullable Throwable throwable) {
    instrumenter.end(context, request, response, throwable);
    return parentContext;
  }

  public static final class AdviceScope {
    private final AtomicReference<AsyncHandlerData> state;
    private final Scope scope;

    @Nullable
    public static AdviceScope start(
        Instrumenter<Request, Response> instrumenter, Request request, AsyncHandler<?> handler) {
      Context parentContext = Context.current();
      if (!instrumenter.shouldStart(parentContext, request)) {
        return null;
      }

      Context context = instrumenter.start(parentContext, request);
      AtomicReference<AsyncHandlerData> state =
          new AtomicReference<>(
              new AsyncHandlerData(parentContext, context, request, instrumenter));
      ASYNC_HANDLER_DATA.set(handler, state);
      return new AdviceScope(state, context.makeCurrent());
    }

    private AdviceScope(AtomicReference<AsyncHandlerData> state, Scope scope) {
      this.state = state;
      this.scope = scope;
    }

    public void end(@Nullable Throwable throwable) {
      scope.close();
      if (throwable != null) {
        AsyncHandlerData data = state.getAndSet(null);
        if (data != null) {
          data.end(null, throwable);
        }
      }
    }
  }
}
