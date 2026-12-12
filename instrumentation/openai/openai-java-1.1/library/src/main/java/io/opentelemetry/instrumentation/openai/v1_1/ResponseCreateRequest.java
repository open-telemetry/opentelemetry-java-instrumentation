/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import com.openai.models.responses.ResponseCreateParams;

final class ResponseCreateRequest implements OpenAiRequest {

  private final ResponseCreateParams request;
  private final boolean streaming;
  private final OpenAiServerAddress serverAddress;

  static ResponseCreateRequest create(
      ResponseCreateParams request, OpenAiServerAddress serverAddress) {
    return new ResponseCreateRequest(request, false, serverAddress);
  }

  static ResponseCreateRequest createStreaming(
      ResponseCreateParams request, OpenAiServerAddress serverAddress) {
    return new ResponseCreateRequest(request, true, serverAddress);
  }

  private ResponseCreateRequest(
      ResponseCreateParams request, boolean streaming, OpenAiServerAddress serverAddress) {
    this.request = request;
    this.streaming = streaming;
    this.serverAddress = serverAddress;
  }

  ResponseCreateParams getRequest() {
    return request;
  }

  boolean isStreaming() {
    return streaming;
  }

  @Override
  public OpenAiServerAddress getServerAddress() {
    return serverAddress;
  }
}
