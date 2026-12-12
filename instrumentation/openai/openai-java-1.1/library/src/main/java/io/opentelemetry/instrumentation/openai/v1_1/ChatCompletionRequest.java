/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import com.openai.models.chat.completions.ChatCompletionCreateParams;

final class ChatCompletionRequest implements OpenAiRequest {

  private final ChatCompletionCreateParams request;
  private final boolean streaming;
  private final OpenAiServerAddress serverAddress;

  static ChatCompletionRequest create(
      ChatCompletionCreateParams request, OpenAiServerAddress serverAddress) {
    return new ChatCompletionRequest(request, false, serverAddress);
  }

  static ChatCompletionRequest createStreaming(
      ChatCompletionCreateParams request, OpenAiServerAddress serverAddress) {
    return new ChatCompletionRequest(request, true, serverAddress);
  }

  private ChatCompletionRequest(
      ChatCompletionCreateParams request, boolean streaming, OpenAiServerAddress serverAddress) {
    this.request = request;
    this.streaming = streaming;
    this.serverAddress = serverAddress;
  }

  ChatCompletionCreateParams getRequest() {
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
