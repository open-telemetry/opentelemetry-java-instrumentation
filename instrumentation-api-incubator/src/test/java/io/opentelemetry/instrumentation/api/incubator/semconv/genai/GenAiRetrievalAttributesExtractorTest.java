/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.genai;

import static io.opentelemetry.api.common.AttributeKey.longKey;
import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.api.common.AttributeKey.valueKey;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.api.common.KeyValue;
import io.opentelemetry.api.common.Value;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import javax.annotation.Nullable;
import org.junit.jupiter.api.Test;

class GenAiRetrievalAttributesExtractorTest {

  private static final AttributeKey<String> GEN_AI_OPERATION_NAME =
      stringKey("gen_ai.operation.name");
  private static final AttributeKey<Value<?>> GEN_AI_RETRIEVAL_DOCUMENTS =
      valueKey("gen_ai.retrieval.documents");
  private static final AttributeKey<String> GEN_AI_RETRIEVAL_QUERY_TEXT =
      stringKey("gen_ai.retrieval.query.text");
  private static final AttributeKey<Long> GEN_AI_RETRIEVAL_TOP_K =
      longKey("gen_ai.retrieval.top_k");

  private static final Value<?> DOCUMENTS =
      Value.of(Value.of(KeyValue.of("id", Value.of("doc_123"))));

  @Test
  void shouldExtractRetrievalAttributesWithoutContentByDefault() {
    AttributesExtractor<String, Value<?>> extractor =
        GenAiRetrievalAttributesExtractor.create(new TestRetrievalGetter());

    assertThat(startAttributes(extractor))
        .isEqualTo(
            Attributes.builder()
                .put(GEN_AI_OPERATION_NAME, "retrieval")
                .put(GEN_AI_RETRIEVAL_TOP_K, 5L)
                .build());
    assertThat(endAttributes(extractor, DOCUMENTS, null)).isEqualTo(Attributes.empty());
  }

  @Test
  void shouldExtractContentWhenCaptureMessageContentEnabled() {
    AttributesExtractor<String, Value<?>> extractor =
        GenAiRetrievalAttributesExtractor.builder(new TestRetrievalGetter())
            .setCaptureMessageContent(true)
            .build();

    assertThat(startAttributes(extractor))
        .isEqualTo(
            Attributes.builder()
                .put(GEN_AI_OPERATION_NAME, "retrieval")
                .put(GEN_AI_RETRIEVAL_TOP_K, 5L)
                .put(GEN_AI_RETRIEVAL_QUERY_TEXT, "weather in Paris")
                .build());
    assertThat(endAttributes(extractor, DOCUMENTS, null))
        .isEqualTo(Attributes.builder().put(GEN_AI_RETRIEVAL_DOCUMENTS, DOCUMENTS).build());
  }

  @Test
  void shouldExtractErrorType() {
    AttributesExtractor<String, Value<?>> extractor =
        GenAiRetrievalAttributesExtractor.create(new TestRetrievalGetter());

    assertThat(endAttributes(extractor, null, new IllegalStateException("failed")))
        .isEqualTo(Attributes.builder().put(ERROR_TYPE, "java.lang.IllegalStateException").build());
  }

  private static Attributes startAttributes(AttributesExtractor<String, Value<?>> extractor) {
    AttributesBuilder attributes = Attributes.builder();
    extractor.onStart(attributes, Context.root(), "weather in Paris");
    return attributes.build();
  }

  private static Attributes endAttributes(
      AttributesExtractor<String, Value<?>> extractor,
      @Nullable Value<?> response,
      @Nullable Throwable error) {
    AttributesBuilder attributes = Attributes.builder();
    extractor.onEnd(attributes, Context.root(), "weather in Paris", response, error);
    return attributes.build();
  }

  private static class TestRetrievalGetter
      implements GenAiRetrievalAttributesGetter<String, Value<?>> {

    @Override
    public Long getRetrievalTopK(String request) {
      return 5L;
    }

    @Override
    public String getRetrievalQueryText(String request) {
      return request;
    }

    @Nullable
    @Override
    public Value<?> getRetrievalDocuments(String request, @Nullable Value<?> response) {
      return response;
    }
  }
}
