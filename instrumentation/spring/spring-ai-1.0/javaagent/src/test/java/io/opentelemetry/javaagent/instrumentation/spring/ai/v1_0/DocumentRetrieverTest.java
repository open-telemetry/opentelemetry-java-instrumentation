/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0;

import static io.opentelemetry.api.common.AttributeKey.longKey;
import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.api.common.AttributeKey.valueKey;
import static io.opentelemetry.api.trace.SpanKind.INTERNAL;
import static io.opentelemetry.instrumentation.api.internal.SemconvExceptionSignal.emitExceptionAsSpanEvents;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static java.util.Arrays.asList;
import static java.util.Collections.emptyList;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.KeyValue;
import io.opentelemetry.api.common.Value;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.AttributeAssertion;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.ai.document.Document;
import org.springframework.ai.rag.Query;
import org.springframework.ai.rag.retrieval.search.DocumentRetriever;
import org.springframework.ai.rag.retrieval.search.VectorStoreDocumentRetriever;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;

class DocumentRetrieverTest {

  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.spring-ai-1.0";
  private static final String QUERY_TEXT = "weather in Paris";
  private static final List<Document> DOCUMENTS =
      asList(
          Document.builder().id("doc_123").text("Paris is rainy").score(0.95).build(),
          Document.builder().id("doc_456").text("Paris is in France").build());
  private static final Value<?> CAPTURED_DOCUMENTS =
      Value.of(
          Value.of(KeyValue.of("id", Value.of("doc_123")), KeyValue.of("score", Value.of(0.95))),
          Value.of(KeyValue.of("id", Value.of("doc_456"))));
  private static final boolean CAPTURE_MESSAGE_CONTENT =
      Boolean.getBoolean("otel.instrumentation.genai.capture-message-content");

  private static final AttributeKey<String> GEN_AI_OPERATION_NAME =
      stringKey("gen_ai.operation.name");
  private static final AttributeKey<Value<?>> GEN_AI_RETRIEVAL_DOCUMENTS =
      valueKey("gen_ai.retrieval.documents");
  private static final AttributeKey<String> GEN_AI_RETRIEVAL_QUERY_TEXT =
      stringKey("gen_ai.retrieval.query.text");
  private static final AttributeKey<Long> GEN_AI_RETRIEVAL_TOP_K =
      longKey("gen_ai.retrieval.top_k");

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void vectorStoreRetrieverRecordsTopK() {
    DocumentRetriever retriever =
        VectorStoreDocumentRetriever.builder()
            .vectorStore(new TestVectorStore(DOCUMENTS))
            .topK(3)
            .build();

    List<Document> result =
        testing.runWithSpan("parent", () -> retriever.retrieve(new Query(QUERY_TEXT)));

    assertThat(result).isEqualTo(DOCUMENTS);
    assertRetrievalTrace(3L, CAPTURED_DOCUMENTS);
    assertDurationMetric(null);
  }

  @Test
  void customRetriever() {
    DocumentRetriever retriever = new TestRetriever(DOCUMENTS);

    List<Document> result =
        testing.runWithSpan("parent", () -> retriever.apply(new Query(QUERY_TEXT)));

    assertThat(result).isEqualTo(DOCUMENTS);
    assertRetrievalTrace(null, CAPTURED_DOCUMENTS);
    assertDurationMetric(null);
  }

  @Test
  void lambdaRetrieverWithoutMatches() {
    DocumentRetriever retriever = query -> emptyList();

    testing.runWithSpan("parent", () -> retriever.retrieve(new Query(QUERY_TEXT)));

    assertRetrievalTrace(null, Value.of(new ArrayList<>()));
  }

  @Test
  void delegatingRetrieverRecordsSingleSpan() {
    DocumentRetriever delegate = new TestRetriever(DOCUMENTS);
    DocumentRetriever retriever = new DelegatingRetriever(delegate);

    testing.runWithSpan("parent", () -> retriever.retrieve(new Query(QUERY_TEXT)));

    assertRetrievalTrace(null, CAPTURED_DOCUMENTS);
  }

  @Test
  void error() {
    IllegalStateException error = new IllegalStateException("retrieval failed");
    DocumentRetriever retriever = new FailingRetriever(error);

    assertThatThrownBy(() -> retriever.retrieve(new Query(QUERY_TEXT))).isSameAs(error);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("retrieval")
                .hasKind(INTERNAL)
                .hasNoParent()
                .hasStatus(StatusData.error())
                .hasAttribute(ERROR_TYPE, error.getClass().getName())
                .hasException(emitExceptionAsSpanEvents() ? error : null)));
    assertDurationMetric(error.getClass().getName());
  }

  private static void assertRetrievalTrace(@Nullable Long topK, Value<?> documents) {
    List<AttributeAssertion> attributes = new ArrayList<>();
    attributes.add(equalTo(GEN_AI_OPERATION_NAME, "retrieval"));
    attributes.add(equalTo(GEN_AI_RETRIEVAL_TOP_K, topK));
    if (CAPTURE_MESSAGE_CONTENT) {
      attributes.add(equalTo(GEN_AI_RETRIEVAL_QUERY_TEXT, QUERY_TEXT));
      attributes.add(equalTo(GEN_AI_RETRIEVAL_DOCUMENTS, documents));
    }
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasKind(INTERNAL).hasNoParent(),
            span ->
                span.hasName("retrieval")
                    .hasKind(INTERNAL)
                    .hasParent(trace.getSpan(0))
                    .hasStatus(StatusData.unset())
                    .hasAttributesSatisfyingExactly(attributes)));
  }

  private static void assertDurationMetric(@Nullable String errorType) {
    testing.waitAndAssertMetrics(
        INSTRUMENTATION_NAME,
        "gen_ai.retrieval.duration",
        metrics ->
            metrics.anySatisfy(metric ->
                assertThat(metric)
                    .hasUnit("s")
                    .hasHistogramSatisfying(histogram ->
                        histogram.hasPointsSatisfying(point ->
                            point
                                .hasCount(1)
                                .hasAttributesSatisfyingExactly(
                                    equalTo(GEN_AI_OPERATION_NAME, "retrieval"),
                                    equalTo(ERROR_TYPE, errorType))))));
  }

  private static class TestRetriever implements DocumentRetriever {
    private final List<Document> documents;

    TestRetriever(List<Document> documents) {
      this.documents = documents;
    }

    @Override
    public List<Document> retrieve(Query query) {
      return documents;
    }
  }

  private static class DelegatingRetriever implements DocumentRetriever {
    private final DocumentRetriever delegate;

    DelegatingRetriever(DocumentRetriever delegate) {
      this.delegate = delegate;
    }

    @Override
    public List<Document> retrieve(Query query) {
      return delegate.retrieve(query);
    }
  }

  private static class FailingRetriever implements DocumentRetriever {
    private final RuntimeException error;

    FailingRetriever(RuntimeException error) {
      this.error = error;
    }

    @Override
    public List<Document> retrieve(Query query) {
      throw error;
    }
  }

  private static class TestVectorStore implements VectorStore {
    private final List<Document> documents;

    TestVectorStore(List<Document> documents) {
      this.documents = documents;
    }

    @Override
    public void add(List<Document> documents) {
      throw new UnsupportedOperationException();
    }

    @Override
    public void delete(List<String> idList) {
      throw new UnsupportedOperationException();
    }

    @Override
    public void delete(Filter.Expression filterExpression) {
      throw new UnsupportedOperationException();
    }

    @Override
    public List<Document> similaritySearch(SearchRequest request) {
      return documents;
    }
  }
}
