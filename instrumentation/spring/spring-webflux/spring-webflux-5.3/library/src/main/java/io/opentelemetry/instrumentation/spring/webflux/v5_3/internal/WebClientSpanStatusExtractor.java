/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.webflux.v5_3.internal;

import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.instrumentation.api.instrumenter.SpanStatusBuilder;
import io.opentelemetry.instrumentation.api.instrumenter.SpanStatusExtractor;
import javax.annotation.Nullable;
import org.springframework.web.reactive.function.client.ClientRequest;

final class WebClientSpanStatusExtractor
    implements SpanStatusExtractor<ClientRequest, WebClientResponse> {
  private final SpanStatusExtractor<ClientRequest, WebClientResponse> delegate;

  WebClientSpanStatusExtractor(SpanStatusExtractor<ClientRequest, WebClientResponse> delegate) {
    this.delegate = delegate;
  }

  @Override
  public void extract(
      SpanStatusBuilder spanStatusBuilder,
      ClientRequest request,
      @Nullable WebClientResponse result,
      @Nullable Throwable error) {
    if (result == WebClientResponse.noResponse() && error == null) {
      spanStatusBuilder.setStatus(
          StatusCode.ERROR, "The underlying HTTP client completed without emitting a response.");
    } else {
      delegate.extract(spanStatusBuilder, request, result, error);
    }
  }
}
