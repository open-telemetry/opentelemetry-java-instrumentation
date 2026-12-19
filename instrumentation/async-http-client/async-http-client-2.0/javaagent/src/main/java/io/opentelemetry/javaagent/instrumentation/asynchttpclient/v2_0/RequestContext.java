/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0;

import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.instrumenter;

import io.netty.handler.codec.http.HttpVersion;
import io.opentelemetry.context.Context;
import io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.ResponseFutureState;
import javax.annotation.Nullable;
import org.asynchttpclient.Request;
import org.asynchttpclient.Response;

public class RequestContext {
  private final Context parentContext;
  private final Request request;
  private boolean cancelledCompletion;
  @Nullable private Context context;
  @Nullable private volatile ResponseFutureState responseState;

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

  @Nullable
  HttpVersion getHttpVersion() {
    ResponseFutureState state = responseState;
    return state == null ? null : state.httpVersion;
  }

  void setResponseState(ResponseFutureState responseState) {
    this.responseState = responseState;
  }

  public void end(@Nullable Response response, @Nullable Throwable error) {
    Context context = getContext();
    if (context != null) {
      instrumenter().end(context, this, response, error);
    }
  }

  public void endCancelledCompletion() {
    cancelledCompletion = true;
    end(null, null);
  }

  public boolean isCancelledCompletion() {
    return cancelledCompletion;
  }
}
