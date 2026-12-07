/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.bootstrap.internal.JavaagentHttpClientInstrumenters;
import java.lang.ref.WeakReference;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nullable;
import org.asynchttpclient.AsyncHandler;
import org.asynchttpclient.ListenableFuture;
import org.asynchttpclient.Request;
import org.asynchttpclient.Response;
import org.asynchttpclient.netty.NettyResponseFuture;

public class AsyncHttpClientSingletons {
  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.async-http-client-2.0";

  private static final Instrumenter<RequestContext, Response> instrumenter;
  public static final VirtualField<AsyncHandler<?>, AsyncHandlerRequestState<RequestContext>>
      ASYNC_HANDLER_REQUEST_STATE;
  public static final VirtualField<Request, Context> REQUEST_CONTEXT;
  public static final VirtualField<NettyResponseFuture<?>, AsyncHandlerRequestState<RequestContext>>
      RESPONSE_FUTURE_REQUEST_CONTEXT;
  public static final VirtualField<ListenableFuture<?>, AsyncHandlerRequestState<RequestContext>>
      LISTENABLE_FUTURE_REQUEST_STATE;
  public static final VirtualField<CompletableFuture<?>, NativeFutureReference> COMPLETION_OWNER;
  private static final ScopedThreadValue<AsyncHandlerRequestState<RequestContext>>
      currentRequestState;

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
    LISTENABLE_FUTURE_REQUEST_STATE =
        VirtualField.find(ListenableFuture.class, AsyncHandlerRequestState.class);
    COMPLETION_OWNER = VirtualField.find(CompletableFuture.class, NativeFutureReference.class);
    currentRequestState = new ScopedThreadValue<>();
  }

  public static Instrumenter<RequestContext, Response> instrumenter() {
    return instrumenter;
  }

  static ScopedThreadValue<AsyncHandlerRequestState<RequestContext>> currentRequestState() {
    return currentRequestState;
  }

  static void associateRequestState(
      ListenableFuture<?> future, AsyncHandlerRequestState<RequestContext> requestState) {
    if (requestState.get() == null) {
      return;
    }
    if (future instanceof NettyResponseFuture<?>) {
      associateResponseFuture((NettyResponseFuture<?>) future, requestState);
    } else if (LISTENABLE_FUTURE_REQUEST_STATE.get(future) == null) {
      LISTENABLE_FUTURE_REQUEST_STATE.set(future, requestState);
    }
  }

  static void associateResponseFuture(
      NettyResponseFuture<?> future, AsyncHandlerRequestState<RequestContext> requestState) {
    if (requestState.get() == null || RESPONSE_FUTURE_REQUEST_CONTEXT.get(future) != null) {
      return;
    }
    RESPONSE_FUTURE_REQUEST_CONTEXT.set(future, requestState);
    RequestContext requestContext = requestState.get();
    if (requestContext != null) {
      requestContext.setNettyRequest(future.getNettyRequest());
    }
  }

  static final class NativeFutureReference {
    // The native future can reach the bridge through its source's completion callback.
    private final WeakReference<NettyResponseFuture<?>> future;

    NativeFutureReference(NettyResponseFuture<?> future) {
      this.future = new WeakReference<>(future);
    }

    @Nullable
    NettyResponseFuture<?> get() {
      return future.get();
    }
  }

  private AsyncHttpClientSingletons() {}
}
