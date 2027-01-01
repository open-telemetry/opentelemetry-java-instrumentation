/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.genai;

import static io.opentelemetry.api.common.AttributeKey.longKey;
import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.api.common.AttributeKey.valueKey;
import static io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiAttributesExtractor.GEN_AI_OPERATION_NAME;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static java.util.Objects.requireNonNull;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.api.common.Value;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import javax.annotation.Nullable;

/**
 * Extractor of GenAI retrieval attributes for {@code retrieval} spans.
 *
 * <p>This class delegates to a type-specific {@link GenAiRetrievalAttributesGetter} for individual
 * attribute extraction from request/response objects.
 */
public final class GenAiRetrievalAttributesExtractor<REQUEST, RESPONSE>
    implements AttributesExtractor<REQUEST, RESPONSE> {

  // copied from GenAiIncubatingAttributes
  private static final AttributeKey<Value<?>> GEN_AI_RETRIEVAL_DOCUMENTS =
      valueKey("gen_ai.retrieval.documents");
  private static final AttributeKey<String> GEN_AI_RETRIEVAL_QUERY_TEXT =
      stringKey("gen_ai.retrieval.query.text");
  private static final AttributeKey<Long> GEN_AI_RETRIEVAL_TOP_K =
      longKey("gen_ai.retrieval.top_k");

  /** Creates the GenAI retrieval attributes extractor with default configuration. */
  public static <REQUEST, RESPONSE> AttributesExtractor<REQUEST, RESPONSE> create(
      GenAiRetrievalAttributesGetter<REQUEST, RESPONSE> attributesGetter) {
    return builder(attributesGetter).build();
  }

  /**
   * Returns a new {@link GenAiRetrievalAttributesExtractorBuilder} that can be used to configure
   * the GenAI retrieval attributes extractor.
   */
  public static <REQUEST, RESPONSE>
      GenAiRetrievalAttributesExtractorBuilder<REQUEST, RESPONSE> builder(
          GenAiRetrievalAttributesGetter<REQUEST, RESPONSE> attributesGetter) {
    return new GenAiRetrievalAttributesExtractorBuilder<>(
        requireNonNull(attributesGetter, "attributesGetter"));
  }

  private final GenAiRetrievalAttributesGetter<REQUEST, RESPONSE> getter;
  private final boolean captureMessageContent;

  GenAiRetrievalAttributesExtractor(
      GenAiRetrievalAttributesGetter<REQUEST, RESPONSE> getter, boolean captureMessageContent) {
    this.getter = getter;
    this.captureMessageContent = captureMessageContent;
  }

  @Override
  public void onStart(AttributesBuilder attributes, Context parentContext, REQUEST request) {
    attributes.put(GEN_AI_OPERATION_NAME, getter.getOperationName(request));
    attributes.put(GEN_AI_RETRIEVAL_TOP_K, getter.getRetrievalTopK(request));
    if (captureMessageContent) {
      attributes.put(GEN_AI_RETRIEVAL_QUERY_TEXT, getter.getRetrievalQueryText(request));
    }
  }

  @Override
  public void onEnd(
      AttributesBuilder attributes,
      Context context,
      REQUEST request,
      @Nullable RESPONSE response,
      @Nullable Throwable error) {
    if (captureMessageContent) {
      attributes.put(GEN_AI_RETRIEVAL_DOCUMENTS, getter.getRetrievalDocuments(request, response));
    }
    attributes.put(ERROR_TYPE, getter.getErrorType(request, response, error));
  }
}
