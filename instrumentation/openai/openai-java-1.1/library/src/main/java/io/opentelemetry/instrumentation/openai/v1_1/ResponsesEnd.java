/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import com.openai.models.responses.Response;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.internal.InstrumenterUtil;
import javax.annotation.Nullable;

final class ResponsesEnd {

  static void end(
      Instrumenter<ResponseCreateRequest, Response> instrumenter,
      Context context,
      ResponseCreateRequest request,
      @Nullable Response response,
      @Nullable String eventErrorType,
      @Nullable Throwable error) {
    if (error != null) {
      instrumenter.end(context, request, response, error);
      return;
    }
    if (eventErrorType != null) {
      InstrumenterUtil.endWithError(instrumenter, context, request, response, eventErrorType, null);
    } else if (response != null && ResponsesAttributesGetter.isFailed(response)) {
      String errorType =
          response
              ._error()
              .asKnown()
              .flatMap(responseError -> responseError._code().asKnown())
              .flatMap(code -> code._value().asString())
              .filter(code -> !code.trim().isEmpty())
              .orElse("_OTHER");
      InstrumenterUtil.endWithError(instrumenter, context, request, response, errorType, null);
    } else {
      instrumenter.end(context, request, response, null);
    }
  }

  private ResponsesEnd() {}
}
