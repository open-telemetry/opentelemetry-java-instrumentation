/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.httpclient.v4_0;

import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.instrumentation.vertx.httpclient.common.v3_0.HttpClientRequestState;
import io.opentelemetry.javaagent.instrumentation.vertx.httpclient.common.v3_0.VertxClientInstrumenterFactory;
import io.vertx.core.http.HttpClientRequest;
import io.vertx.core.http.HttpClientResponse;

public class VertxClientSingletons {

  private static final Instrumenter<HttpClientRequest, HttpClientResponse> instrumenter =
      VertxClientInstrumenterFactory.create(
          "io.opentelemetry.vertx-http-client-4.0", new Vertx4HttpAttributesGetter());

  public static final VirtualField<HttpClientRequest, HttpClientRequestState> REQUEST_STATE =
      VirtualField.find(HttpClientRequest.class, HttpClientRequestState.class);

  public static Instrumenter<HttpClientRequest, HttpClientResponse> instrumenter() {
    return instrumenter;
  }

  private VertxClientSingletons() {}
}
