/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;

import com.openai.models.embeddings.CreateEmbeddingResponse;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiAttributesGetter;
import java.util.List;
import javax.annotation.Nullable;

final class EmbeddingAttributesGetter
    implements GenAiAttributesGetter<EmbeddingRequest, CreateEmbeddingResponse> {

  EmbeddingAttributesGetter() {}

  @Override
  public String getOperationName(EmbeddingRequest request) {
    return GenAiAttributes.GenAiOperationNameIncubatingValues.EMBEDDINGS;
  }

  @Override
  public String getSystem(EmbeddingRequest request) {
    return GenAiAttributes.GenAiProviderNameIncubatingValues.OPENAI;
  }

  @Nullable
  @Override
  public String getErrorType(
      EmbeddingRequest request,
      @Nullable CreateEmbeddingResponse response,
      @Nullable Throwable error) {
    return OpenAiErrorType.getErrorType(error);
  }

  @Nullable
  @Override
  public String getRequestModel(EmbeddingRequest request) {
    return request
        .getRequest()
        ._model()
        .asKnown()
        .flatMap(model -> model._value().asString())
        .orElse(null);
  }

  @Override
  public boolean isRequestStreaming(EmbeddingRequest request) {
    return false;
  }

  @Nullable
  @Override
  public Long getRequestSeed(EmbeddingRequest request) {
    return null;
  }

  @Nullable
  @Override
  public List<String> getRequestEncodingFormats(EmbeddingRequest request) {
    return request
        .getRequest()
        ._encodingFormat()
        .asKnown()
        .flatMap(format -> format._value().asString())
        .map(format -> singletonList(format))
        .orElse(null);
  }

  @Nullable
  @Override
  public Double getRequestFrequencyPenalty(EmbeddingRequest request) {
    return null;
  }

  @Nullable
  @Override
  public Long getRequestMaxTokens(EmbeddingRequest request) {
    return null;
  }

  @Nullable
  @Override
  public Double getRequestPresencePenalty(EmbeddingRequest request) {
    return null;
  }

  @Nullable
  @Override
  public List<String> getRequestStopSequences(EmbeddingRequest request) {
    return null;
  }

  @Nullable
  @Override
  public Double getRequestTemperature(EmbeddingRequest request) {
    return null;
  }

  @Nullable
  @Override
  public Double getRequestTopK(EmbeddingRequest request) {
    return null;
  }

  @Nullable
  @Override
  public Double getRequestTopP(EmbeddingRequest request) {
    return null;
  }

  @Override
  public List<String> getResponseFinishReasons(
      EmbeddingRequest request, @Nullable CreateEmbeddingResponse response) {
    return emptyList();
  }

  @Nullable
  @Override
  public String getResponseId(
      EmbeddingRequest request, @Nullable CreateEmbeddingResponse response) {
    return null;
  }

  @Nullable
  @Override
  public String getResponseModel(
      EmbeddingRequest request, @Nullable CreateEmbeddingResponse response) {
    if (response == null) {
      return null;
    }
    return response._model().asKnown().orElse(null);
  }

  @Nullable
  @Override
  public Long getUsageInputTokens(
      EmbeddingRequest request, @Nullable CreateEmbeddingResponse response) {
    if (response == null) {
      return null;
    }
    return response
        ._usage()
        .asKnown()
        .flatMap(usage -> usage._promptTokens().asKnown())
        .orElse(null);
  }

  @Nullable
  @Override
  public Long getUsageOutputTokens(
      EmbeddingRequest request, @Nullable CreateEmbeddingResponse response) {
    return null;
  }
}
