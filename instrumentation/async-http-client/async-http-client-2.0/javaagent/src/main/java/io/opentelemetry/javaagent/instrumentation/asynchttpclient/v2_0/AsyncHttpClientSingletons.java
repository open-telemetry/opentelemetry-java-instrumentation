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
import io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientInstrumentation.ExecuteRequestAdvice.ExecuteRequestState;
import org.asynchttpclient.AsyncHandler;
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
  private static final ScopedThreadValue<AsyncHandlerRequestState<RequestContext>>
      currentRequestState;
  private static final ScopedThreadValue<ExecuteRequestState> currentExecution =
      new ScopedThreadValue<>();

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
    currentRequestState = new ScopedThreadValue<>();
  }

  public static Instrumenter<RequestContext, Response> instrumenter() {
    return instrumenter;
  }

  static ScopedThreadValue<AsyncHandlerRequestState<RequestContext>> currentRequestState() {
    return currentRequestState;
  }

  static ScopedThreadValue<ExecuteRequestState> currentExecution() {
    return currentExecution;
  }

  private AsyncHttpClientSingletons() {}
}
