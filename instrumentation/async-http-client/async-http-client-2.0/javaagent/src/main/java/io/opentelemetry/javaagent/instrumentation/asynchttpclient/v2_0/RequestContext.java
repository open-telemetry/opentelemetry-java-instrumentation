/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0;

import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.instrumenter;

import io.opentelemetry.context.Context;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nullable;
import org.asynchttpclient.Request;
import org.asynchttpclient.Response;
import org.asynchttpclient.netty.request.NettyRequest;

public class RequestContext {
  private final Context parentContext;
  private final Request request;
  private final AtomicBoolean ended = new AtomicBoolean();
  @Nullable private AsyncHandlerRequestState<RequestContext> handlerState;
  @Nullable private AsyncHandlerRequestState<RequestContext> responseFutureState;
  private boolean cancelledCompletion;
  @Nullable private Context context;
  @Nullable private NettyRequest nettyRequest;

  public RequestContext(Context parentContext, Request request) {
    this.parentContext = parentContext;
    this.request = request;
  }

  public Context getParentContext() {
    return parentContext;
  }

  public Request getRequest() {
    return request;
  }

  @Nullable
  public Context getContext() {
    return context;
  }

  public void setContext(Context context) {
    this.context = context;
  }

  void setHandlerState(AsyncHandlerRequestState<RequestContext> handlerState) {
    this.handlerState = handlerState;
  }

  boolean clearFromHandlerState() {
    AsyncHandlerRequestState<RequestContext> state = handlerState;
    return state != null && state.clearIf(this);
  }

  boolean isCurrentInHandlerState() {
    AsyncHandlerRequestState<RequestContext> state = handlerState;
    return state != null && state.get() == this;
  }

  void setResponseFutureState(AsyncHandlerRequestState<RequestContext> state) {
    if (responseFutureState == null) {
      responseFutureState = state;
    }
  }

  void clearFromResponseFutureState() {
    AsyncHandlerRequestState<RequestContext> state = responseFutureState;
    if (state != null) {
      state.clearIf(this);
    }
  }

  @Nullable
  public NettyRequest getNettyRequest() {
    return nettyRequest;
  }

  public void setNettyRequest(NettyRequest nettyRequest) {
    this.nettyRequest = nettyRequest;
  }

  public void end(@Nullable Response response, @Nullable Throwable error) {
    Context context = getContext();
    if (context != null && ended.compareAndSet(false, true)) {
      instrumenter().end(context, this, response, error);
    }
  }

  public void endCancelledCompletion() {
    Context context = getContext();
    if (context != null && ended.compareAndSet(false, true)) {
      cancelledCompletion = true;
      instrumenter().end(context, this, null, null);
    }
  }

  public boolean isCancelledCompletion() {
    return cancelledCompletion;
  }
}
