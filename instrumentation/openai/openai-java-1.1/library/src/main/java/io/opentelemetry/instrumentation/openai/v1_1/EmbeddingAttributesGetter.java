/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;

import com.openai.models.embeddings.CreateEmbeddingResponse;
import com.openai.models.embeddings.EmbeddingCreateParams;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiAttributesGetter;
import java.util.List;
import javax.annotation.Nullable;

final class EmbeddingAttributesGetter
    implements GenAiAttributesGetter<EmbeddingCreateParams, CreateEmbeddingResponse> {

  EmbeddingAttributesGetter() {}

  @Override
  public String getOperationName(EmbeddingCreateParams request) {
    return GenAiAttributes.GenAiOperationNameIncubatingValues.EMBEDDINGS;
  }

  @Override
  public String getSystem(EmbeddingCreateParams request) {
    return GenAiAttributes.GenAiProviderNameIncubatingValues.OPENAI;
  }

  @Nullable
  @Override
  public String getErrorType(
      EmbeddingCreateParams request,
      @Nullable CreateEmbeddingResponse response,
      @Nullable Throwable error) {
    return OpenAiErrorType.getErrorType(error);
  }

  @Nullable
  @Override
  public String getRequestModel(EmbeddingCreateParams request) {
    return request._model().asKnown().flatMap(model -> model._value().asString()).orElse(null);
  }

  @Override
  public boolean isRequestStreaming(EmbeddingCreateParams request) {
    return false;
  }

  @Nullable
  @Override
  public Long getRequestSeed(EmbeddingCreateParams request) {
    return null;
  }

  @Nullable
  @Override
  public List<String> getRequestEncodingFormats(EmbeddingCreateParams request) {
    return request
        ._encodingFormat()
        .asKnown()
        .flatMap(format -> format._value().asString())
        .map(format -> singletonList(format))
        .orElse(null);
  }

  @Nullable
  @Override
  public Double getRequestFrequencyPenalty(EmbeddingCreateParams request) {
    return null;
  }

  @Nullable
  @Override
  public Long getRequestMaxTokens(EmbeddingCreateParams request) {
    return null;
  }

  @Nullable
  @Override
  public Double getRequestPresencePenalty(EmbeddingCreateParams request) {
    return null;
  }

  @Nullable
  @Override
  public List<String> getRequestStopSequences(EmbeddingCreateParams request) {
    return null;
  }

  @Nullable
  @Override
  public Double getRequestTemperature(EmbeddingCreateParams request) {
    return null;
  }

  @Nullable
  @Override
  public Double getRequestTopK(EmbeddingCreateParams request) {
    return null;
  }

  @Nullable
  @Override
  public Double getRequestTopP(EmbeddingCreateParams request) {
    return null;
  }

  @Override
  public List<String> getResponseFinishReasons(
      EmbeddingCreateParams request, @Nullable CreateEmbeddingResponse response) {
    return emptyList();
  }

  @Nullable
  @Override
  public String getResponseId(
      EmbeddingCreateParams request, @Nullable CreateEmbeddingResponse response) {
    return null;
  }

  @Nullable
  @Override
  public String getResponseModel(
      EmbeddingCreateParams request, @Nullable CreateEmbeddingResponse response) {
    if (response == null) {
      return null;
    }
    return response._model().asKnown().orElse(null);
  }

  @Nullable
  @Override
  public Long getUsageInputTokens(
      EmbeddingCreateParams request, @Nullable CreateEmbeddingResponse response) {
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
      EmbeddingCreateParams request, @Nullable CreateEmbeddingResponse response) {
    return null;
  }
}
