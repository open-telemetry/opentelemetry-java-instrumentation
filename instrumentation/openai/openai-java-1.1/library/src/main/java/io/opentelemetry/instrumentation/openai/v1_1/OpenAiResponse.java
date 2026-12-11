/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import com.openai.models.responses.Response;
import javax.annotation.Nullable;

final class OpenAiResponse {
  @Nullable private final Response response;
  @Nullable private final String errorType;

  static OpenAiResponse create(@Nullable Response response) {
    return create(response, null);
  }

  static OpenAiResponse create(@Nullable Response response, @Nullable String streamErrorCode) {
    String errorType = streamErrorCode;
    if (response != null && "failed".equals(status(response))) {
      errorType =
          response
              ._error()
              .asKnown()
              .flatMap(responseError -> responseError._code().asKnown())
              .flatMap(code -> code._value().asKnown())
              .orElse(ResponsesAttributesGetter.OTHER);
    }
    return new OpenAiResponse(response, errorType);
  }

  private OpenAiResponse(@Nullable Response response, @Nullable String errorType) {
    this.response = response;
    this.errorType = errorType;
  }

  @Nullable
  Response getResponse() {
    return response;
  }

  @Nullable
  String getErrorType() {
    return errorType;
  }

  @Nullable
  static String status(Response response) {
    return response._status().asKnown().flatMap(s -> s._value().asString()).orElse(null);
  }
}
