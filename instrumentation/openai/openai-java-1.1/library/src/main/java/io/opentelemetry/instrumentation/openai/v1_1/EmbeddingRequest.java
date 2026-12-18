/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import com.openai.models.embeddings.EmbeddingCreateParams;

final class EmbeddingRequest implements OpenAiRequest {

  private final EmbeddingCreateParams request;
  private final OpenAiServerAddress serverAddress;

  static EmbeddingRequest create(EmbeddingCreateParams request, OpenAiServerAddress serverAddress) {
    return new EmbeddingRequest(request, serverAddress);
  }

  private EmbeddingRequest(EmbeddingCreateParams request, OpenAiServerAddress serverAddress) {
    this.request = request;
    this.serverAddress = serverAddress;
  }

  EmbeddingCreateParams getRequest() {
    return request;
  }

  @Override
  public OpenAiServerAddress getServerAddress() {
    return serverAddress;
  }
}
