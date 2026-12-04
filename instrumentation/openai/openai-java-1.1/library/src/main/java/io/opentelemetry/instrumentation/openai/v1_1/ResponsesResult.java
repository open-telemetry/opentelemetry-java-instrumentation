/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import com.openai.models.responses.Response;
import javax.annotation.Nullable;

final class ResponsesResult {
  @Nullable final Response response;
  @Nullable final String streamErrorCode;

  ResponsesResult(@Nullable Response response, @Nullable String streamErrorCode) {
    this.response = response;
    this.streamErrorCode = streamErrorCode;
  }
}
