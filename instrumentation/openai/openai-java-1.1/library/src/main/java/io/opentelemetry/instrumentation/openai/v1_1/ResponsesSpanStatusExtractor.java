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
    implements SpanStatusExtractor<ResponseCreateRequest, OpenAiResponse> {

  @Override
  public void extract(
      SpanStatusBuilder spanStatusBuilder,
      ResponseCreateRequest request,
      @Nullable OpenAiResponse response,
      @Nullable Throwable error) {
    if (response != null && response.getErrorType() != null) {
      spanStatusBuilder.setStatus(StatusCode.ERROR);
      return;
    }
    SpanStatusExtractor.getDefault().extract(spanStatusBuilder, request, response, error);
  }
}
