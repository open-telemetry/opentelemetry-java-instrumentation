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
  private final Instrumenter<HttpClientRequest, HttpClientResponse> instrumenter;
  private final AtomicBoolean ended = new AtomicBoolean();
  @Nullable private volatile WeakReference<HttpClientResponse> response;

  public Contexts(
      Context parentContext,
      Context context,
      Instrumenter<HttpClientRequest, HttpClientResponse> instrumenter) {
    this.parentContext = parentContext;
    this.context = context;
    this.instrumenter = instrumenter;
  }

  public void responseReceived(
      HttpClientRequest request, HttpClientResponse response, boolean connect) {
    int status = response.statusCode();
    if (status < 200 && status != 101) {
      return;
    }
    // A response refers back to its request, including with virtual-field fallback storage.
    this.response = new WeakReference<>(response);
    if (status == 101 || (connect && status >= 200 && status < 300)) {
      // Protocol switches complete the HTTP operation without a response-body end event.
      end(request, response, null);
    }
  }

  public void end(
      HttpClientRequest request,
      @Nullable HttpClientResponse response,
      @Nullable Throwable throwable) {
    if (!ended.compareAndSet(false, true)) {
      return;
    }
    WeakReference<HttpClientResponse> responseReference = this.response;
    if (response == null && responseReference != null) {
      response = responseReference.get();
    }
    instrumenter.end(context, request, response, throwable);
  }
}
