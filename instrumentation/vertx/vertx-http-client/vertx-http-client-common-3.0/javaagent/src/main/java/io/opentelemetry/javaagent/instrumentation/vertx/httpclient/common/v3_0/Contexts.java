/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.httpclient.common.v3_0;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.vertx.core.http.HttpClientRequest;
import io.vertx.core.http.HttpClientResponse;
import java.lang.ref.WeakReference;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nullable;

public class Contexts {
  public final Context parentContext;
  public final Context context;
  private final AtomicBoolean ended = new AtomicBoolean();
  @Nullable private volatile WeakReference<HttpClientResponse> response;

  public Contexts(Context parentContext, Context context) {
    this.parentContext = parentContext;
    this.context = context;
  }

  public void setResponse(HttpClientResponse response) {
    // The response references its request, which is the virtual-field key.
    this.response = new WeakReference<>(response);
  }

  public void end(
      Instrumenter<HttpClientRequest, HttpClientResponse> instrumenter,
      HttpClientRequest request,
      @Nullable HttpClientResponse response,
      @Nullable Throwable throwable) {
    if (!ended.compareAndSet(false, true)) {
      return;
    }
    WeakReference<HttpClientResponse> reference = this.response;
    if (response == null && reference != null) {
      response = reference.get();
    }
    instrumenter.end(context, request, response, throwable);
  }
}
