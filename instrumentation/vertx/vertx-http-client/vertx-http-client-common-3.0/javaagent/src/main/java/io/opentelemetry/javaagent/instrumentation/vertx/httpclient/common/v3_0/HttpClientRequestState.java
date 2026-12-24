/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.httpclient.common.v3_0;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.vertx.core.http.HttpClientRequest;
import io.vertx.core.http.HttpClientResponse;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nullable;

public class HttpClientRequestState {
  public final Context parentContext;
  public final Context context;
  private final AtomicBoolean ended = new AtomicBoolean();

  public HttpClientRequestState(Context parentContext, Context context) {
    this.parentContext = parentContext;
    this.context = context;
  }

  public void end(
      Instrumenter<HttpClientRequest, HttpClientResponse> instrumenter,
      HttpClientRequest request,
      @Nullable HttpClientResponse response,
      @Nullable Throwable error) {
    // A synchronous send failure can overlap completion on the Vert.x event loop.
    if (ended.compareAndSet(false, true)) {
      instrumenter.end(context, request, response, error);
    }
  }
}
