/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.bootstrap.internal.JavaagentHttpClientInstrumenters;
import org.asynchttpclient.AsyncHandler;
import org.asynchttpclient.Request;
import org.asynchttpclient.Response;
import org.asynchttpclient.netty.NettyResponseFuture;

public class AsyncHttpClientSingletons {
  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.async-http-client-2.0";

  private static final Instrumenter<RequestContext, Response> instrumenter;
  private static final Object HANDLER_STATE_LOCK = new Object();
  public static final VirtualField<AsyncHandler<?>, AsyncHandlerRequestState<RequestContext>>
      ASYNC_HANDLER_REQUEST_STATE;
  public static final VirtualField<Request, Context> REQUEST_CONTEXT;
  public static final VirtualField<NettyResponseFuture<?>, AsyncHandlerRequestState<RequestContext>>
      RESPONSE_FUTURE_REQUEST_CONTEXT;

  static {
    instrumenter =
        JavaagentHttpClientInstrumenters.create(
            INSTRUMENTATION_NAME,
            new AsyncHttpClientHttpAttributesGetter(),
            new HttpHeaderSetter());

    ASYNC_HANDLER_REQUEST_STATE =
        VirtualField.find(AsyncHandler.class, AsyncHandlerRequestState.class);
    REQUEST_CONTEXT = VirtualField.find(Request.class, Context.class);
    RESPONSE_FUTURE_REQUEST_CONTEXT =
        VirtualField.find(NettyResponseFuture.class, AsyncHandlerRequestState.class);
  }

  public static Instrumenter<RequestContext, Response> instrumenter() {
    return instrumenter;
  }

  static AsyncHandlerRequestState<RequestContext> getOrCreateRequestState(AsyncHandler<?> handler) {
    AsyncHandlerRequestState<RequestContext> state = ASYNC_HANDLER_REQUEST_STATE.get(handler);
    if (state == null) {
      synchronized (HANDLER_STATE_LOCK) {
        state = ASYNC_HANDLER_REQUEST_STATE.get(handler);
        if (state == null) {
          state = new AsyncHandlerRequestState<>();
          ASYNC_HANDLER_REQUEST_STATE.set(handler, state);
        }
      }
    }
    return state;
  }

  static AsyncHandlerRequestState<RequestContext> getOrCreateResponseFutureRequestState(
      NettyResponseFuture<?> responseFuture) {
    AsyncHandlerRequestState<RequestContext> state =
        RESPONSE_FUTURE_REQUEST_CONTEXT.get(responseFuture);
    if (state == null) {
      synchronized (HANDLER_STATE_LOCK) {
        state = RESPONSE_FUTURE_REQUEST_CONTEXT.get(responseFuture);
        if (state == null) {
          state = new AsyncHandlerRequestState<>();
          RESPONSE_FUTURE_REQUEST_CONTEXT.set(responseFuture, state);
        }
      }
    }
    return state;
  }

  private AsyncHttpClientSingletons() {}
}
