/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.instrumentation.api.instrumenter.SpanStatusBuilder;
import io.opentelemetry.instrumentation.api.instrumenter.SpanStatusExtractor;
import javax.annotation.Nullable;

final class ResponsesSpanStatusExtractor
    implements SpanStatusExtractor<ResponseCreateRequest, ResponsesResult> {

  private final ResponsesAttributesGetter getter;

  ResponsesSpanStatusExtractor(ResponsesAttributesGetter getter) {
    this.getter = getter;
  }

  @Override
  public void extract(
      SpanStatusBuilder spanStatusBuilder,
      ResponseCreateRequest request,
      @Nullable ResponsesResult response,
      @Nullable Throwable error) {
    if (getter.getErrorType(request, response, error) != null) {
      spanStatusBuilder.setStatus(StatusCode.ERROR);
      return;
    }
    SpanStatusExtractor.getDefault().extract(spanStatusBuilder, request, response, error);
  }
}
