/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.genai;

import java.util.List;
import javax.annotation.Nullable;

/**
 * An interface for getting GenAI attributes.
 *
 * <p>Instrumentation authors will create implementations of this interface for their specific
 * library/framework. It will be used by the {@link GenAiAttributesExtractor} to obtain the various
 * GenAI attributes in a type-generic way.
 */
public interface GenAiAttributesGetter<REQUEST, RESPONSE> {
  String getOperationName(REQUEST request);

  String getSystem(REQUEST request);

  @Nullable
  String getRequestModel(REQUEST request);

  @Nullable
  default String getOutputType(REQUEST request) {
    return null;
  }

  @Nullable
  default String getRequestPreviousResponseId(REQUEST request) {
    return null;
  }

  @Nullable
  default String getRequestReasoningLevel(REQUEST request) {
    return null;
  }

  boolean isRequestStreaming(REQUEST request);

  @Nullable
  default Long getRequestChoiceCount(REQUEST request) {
    return null;
  }

  @Nullable
  Long getRequestSeed(REQUEST request);

  @Nullable
  List<String> getRequestEncodingFormats(REQUEST request);

  @Nullable
  Double getRequestFrequencyPenalty(REQUEST request);

  @Nullable
  Long getRequestMaxTokens(REQUEST request);

  @Nullable
  Double getRequestPresencePenalty(REQUEST request);

  @Nullable
  List<String> getRequestStopSequences(REQUEST request);

  @Nullable
  Double getRequestTemperature(REQUEST request);

  @Nullable
  Double getRequestTopK(REQUEST request);

  @Nullable
  Double getRequestTopP(REQUEST request);

  List<String> getResponseFinishReasons(REQUEST request, @Nullable RESPONSE response);

  @Nullable
  String getResponseId(REQUEST request, @Nullable RESPONSE response);

  @Nullable
  String getResponseModel(REQUEST request, @Nullable RESPONSE response);

  /** Returns the total input tokens, including tokens read from or written to the cache. */
  @Nullable
  Long getUsageInputTokens(REQUEST request, @Nullable RESPONSE response);

  @Nullable
  default Long getUsageCacheReadInputTokens(REQUEST request, @Nullable RESPONSE response) {
    return null;
  }

  /**
   * Returns the input tokens written to the cache, for {@code
   * gen_ai.usage.cache_write.input_tokens}.
   */
  @Nullable
  default Long getUsageCacheWriteInputTokens(REQUEST request, @Nullable RESPONSE response) {
    return null;
  }

  @Nullable
  Long getUsageOutputTokens(REQUEST request, @Nullable RESPONSE response);

  /**
   * Returns the {@code error.type} value for the operation.
   *
   * <p>The default implementation returns the exception class name, or {@code null} if there is no
   * exception.
   *
   * <p>The cardinality of the error type should be low. Implementations are recommended to document
   * the custom values they support.
   */
  @Nullable
  default String getErrorType(
      REQUEST request, @Nullable RESPONSE response, @Nullable Throwable error) {
    return error == null ? null : error.getClass().getName();
  }

  @Nullable
  default Long getUsageReasoningOutputTokens(REQUEST request, @Nullable RESPONSE response) {
    return null;
  }
}
