/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.httpclient.common.v3_0;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.vertx.core.http.HttpClientRequest;
import io.vertx.core.http.HttpClientResponse;
import javax.annotation.Nullable;

public final class EndRequestAdviceScope {
  private final Instrumenter<HttpClientRequest, HttpClientResponse> instrumenter;
  private final HttpClientRequestState requestState;
  private final Scope scope;

  private EndRequestAdviceScope(
      Instrumenter<HttpClientRequest, HttpClientResponse> instrumenter,
      HttpClientRequestState requestState) {
    this.instrumenter = instrumenter;
    this.requestState = requestState;
    this.scope = requestState.context.makeCurrent();
  }

  @Nullable
  public static EndRequestAdviceScope start(
      Instrumenter<HttpClientRequest, HttpClientResponse> instrumenter,
      HttpClientRequest request,
      VirtualField<HttpClientRequest, HttpClientRequestState> field) {
    // Skip if this request has already been instrumented.
    if (field.get(request) != null) {
      return null;
    }

    Context parentContext = Context.current();
    if (!instrumenter.shouldStart(parentContext, request)) {
      return null;
    }

    HttpClientRequestState requestState =
        new HttpClientRequestState(parentContext, instrumenter.start(parentContext, request));
    field.set(request, requestState);
    return new EndRequestAdviceScope(instrumenter, requestState);
  }

  public void end(HttpClientRequest request, @Nullable Throwable throwable) {
    scope.close();
    if (throwable != null) {
      requestState.end(instrumenter, request, null, throwable);
    }
  }
}
