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
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nullable;

public final class AsyncHandlerData {

  private final Context parentContext;
  private final Context context;
  private final Request request;
  private final Instrumenter<Request, Response> instrumenter;
  private final AtomicBoolean completed = new AtomicBoolean();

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

  @Nullable
  Scope endCallback(
      AsyncHandler<?> handler, @Nullable Response response, @Nullable Throwable throwable) {
    return end(handler, response, throwable) ? parentContext.makeCurrent() : null;
  }

  private boolean end(
      AsyncHandler<?> handler, @Nullable Response response, @Nullable Throwable throwable) {
    if (!completed.compareAndSet(false, true)) {
      return false;
    }
    if (ASYNC_HANDLER_DATA.get(handler) == this) {
      ASYNC_HANDLER_DATA.set(handler, null);
    }
    instrumenter.end(context, request, response, throwable);
    return true;
  }

  public static final class AdviceScope {
    private final AsyncHandlerData data;
    private final Scope scope;

    @Nullable
    public static AdviceScope start(
        Instrumenter<Request, Response> instrumenter, Request request, AsyncHandler<?> handler) {
      Context parentContext = Context.current();
      if (!instrumenter.shouldStart(parentContext, request)) {
        return null;
      }

      Context context = instrumenter.start(parentContext, request);
      AsyncHandlerData data = new AsyncHandlerData(parentContext, context, request, instrumenter);
      ASYNC_HANDLER_DATA.set(handler, data);
      return new AdviceScope(data, context.makeCurrent());
    }

    private AdviceScope(AsyncHandlerData data, Scope scope) {
      this.data = data;
      this.scope = scope;
    }

    public void end(AsyncHandler<?> handler, @Nullable Throwable throwable) {
      scope.close();
      if (throwable != null) {
        data.end(handler, null, throwable);
      }
    }
  }
}
