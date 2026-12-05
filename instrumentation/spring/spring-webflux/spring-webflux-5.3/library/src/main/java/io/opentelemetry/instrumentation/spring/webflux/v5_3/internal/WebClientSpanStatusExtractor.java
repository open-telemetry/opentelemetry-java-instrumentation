/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.webflux.v5_3.internal;

import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.instrumentation.api.instrumenter.SpanStatusBuilder;
import io.opentelemetry.instrumentation.api.instrumenter.SpanStatusExtractor;
import io.opentelemetry.instrumentation.spring.webflux.v5_3.WebClientResponse;
import io.opentelemetry.instrumentation.spring.webflux.v5_3.WebClientResponseUtil;
import javax.annotation.Nullable;
import org.springframework.web.reactive.function.client.ClientRequest;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class WebClientSpanStatusExtractor
    implements SpanStatusExtractor<ClientRequest, WebClientResponse> {
  private final SpanStatusExtractor<ClientRequest, WebClientResponse> delegate;

  public WebClientSpanStatusExtractor(
      SpanStatusExtractor<ClientRequest, WebClientResponse> delegate) {
    this.delegate = delegate;
  }

  @Override
  public void extract(
      SpanStatusBuilder spanStatusBuilder,
      ClientRequest request,
      @Nullable WebClientResponse result,
      @Nullable Throwable error) {
    if (result != null && WebClientResponseUtil.isNoResponse(result)) {
      spanStatusBuilder.setStatus(StatusCode.ERROR);
    } else {
      delegate.extract(spanStatusBuilder, request, result, error);
    }
  }
}
