/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0;

import io.netty.handler.codec.http.HttpVersion;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.bootstrap.internal.JavaagentHttpClientInstrumenters;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nullable;
import org.asynchttpclient.AsyncHandler;
import org.asynchttpclient.ListenableFuture;
import org.asynchttpclient.Response;
import org.asynchttpclient.netty.NettyResponseFuture;

public class AsyncHttpClientSingletons {
  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.async-http-client-2.0";

  private static final Instrumenter<RequestContext, Response> instrumenter =
      JavaagentHttpClientInstrumenters.create(
          INSTRUMENTATION_NAME, new AsyncHttpClientHttpAttributesGetter(), new HttpHeaderSetter());
  static final VirtualField<AsyncHandler<?>, AsyncHandlerRequestState> ASYNC_HANDLER_REQUEST_STATE =
      VirtualField.find(AsyncHandler.class, AsyncHandlerRequestState.class);
  static final VirtualField<NettyResponseFuture<?>, Context> SENDER_CONTEXT =
      VirtualField.find(NettyResponseFuture.class, Context.class);
  private static final VirtualField<ListenableFuture<?>, AsyncHandlerRequestState> WRAPPER_STATE =
      VirtualField.find(ListenableFuture.class, AsyncHandlerRequestState.class);
  static final VirtualField<ListenableFuture<?>, ResponseFutureState> RESPONSE_STATE =
      VirtualField.find(ListenableFuture.class, ResponseFutureState.class);
  static final VirtualField<CompletableFuture<?>, ResponseFutureState> BRIDGE_STATE =
      VirtualField.find(CompletableFuture.class, ResponseFutureState.class);

  public static Instrumenter<RequestContext, Response> instrumenter() {
    return instrumenter;
  }

  // A wrapper can expose its conversion before executeRequest returns. Each side publishes its
  // half before checking for the other, so either order connects the same request and bridge.
  static void associateRequestState(ListenableFuture<?> future, AsyncHandlerRequestState state) {
    if (!(future instanceof NettyResponseFuture<?>)) {
      WRAPPER_STATE.set(future, state);
    }
    ResponseFutureState response = RESPONSE_STATE.get(future);
    if (response != null) {
      response.bind(state);
    }
  }

  static void associateConversion(ListenableFuture<?> wrapper, CompletableFuture<?> bridge) {
    ResponseFutureState response = BRIDGE_STATE.get(bridge);
    if (response != null) {
      RESPONSE_STATE.set(wrapper, response);
      AsyncHandlerRequestState state = WRAPPER_STATE.get(wrapper);
      if (state != null) {
        response.bind(state);
      }
    }
  }

  // Shared by the native future and its conversions without retaining either. Content loading
  // can finish before the outer client publishes which of its submissions it returned.
  static final class ResponseFutureState {
    @Nullable volatile HttpVersion httpVersion;
    @Nullable private AsyncHandlerRequestState state;
    private boolean handlerSkipped;

    void bind(AsyncHandlerRequestState state) {
      synchronized (this) {
        if (this.state != null) {
          return;
        }
        this.state = state;
        // A filter may have hidden the original handler from the sender.
        RequestContext request = state.get();
        if (request != null) {
          request.setResponseState(this);
        }
        if (!handlerSkipped) {
          return;
        }
      }
      endCancelledCompletion(state);
    }

    void handlerSkipped() {
      AsyncHandlerRequestState state;
      synchronized (this) {
        handlerSkipped = true;
        state = this.state;
      }
      if (state != null) {
        endCancelledCompletion(state);
      }
    }

    private static void endCancelledCompletion(AsyncHandlerRequestState state) {
      RequestContext request = state.take();
      if (request != null) {
        request.endCancelledCompletion();
      }
    }
  }

  private AsyncHttpClientSingletons() {}
}
