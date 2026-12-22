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
  private final Contexts contexts;
  private final Scope scope;

  private EndRequestAdviceScope(
      Instrumenter<HttpClientRequest, HttpClientResponse> instrumenter, Contexts contexts) {
    this.instrumenter = instrumenter;
    this.contexts = contexts;
    this.scope = contexts.context.makeCurrent();
  }

  @Nullable
  public static EndRequestAdviceScope start(
      Instrumenter<HttpClientRequest, HttpClientResponse> instrumenter,
      HttpClientRequest request,
      VirtualField<HttpClientRequest, Contexts> field) {
    // Skip if this request has already been instrumented.
    if (field.get(request) != null) {
      return null;
    }

    Context parentContext = Context.current();
    if (!instrumenter.shouldStart(parentContext, request)) {
      return null;
    }

    Contexts contexts = new Contexts(parentContext, instrumenter.start(parentContext, request));
    field.set(request, contexts);
    return new EndRequestAdviceScope(instrumenter, contexts);
  }

  public void end(HttpClientRequest request, @Nullable Throwable throwable) {
    scope.close();
    if (throwable != null) {
      contexts.end(instrumenter, request, null, throwable);
    }
  }
}
