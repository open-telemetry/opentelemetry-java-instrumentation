/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0;

import io.opentelemetry.api.common.KeyValue;
import io.opentelemetry.api.common.Value;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiRetrievalAttributesGetter;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import org.springframework.ai.document.Document;

class SpringAiRetrievalAttributesGetter
    implements GenAiRetrievalAttributesGetter<SpringAiRetrievalRequest, List<Document>> {

  @Nullable
  @Override
  public Long getRetrievalTopK(SpringAiRetrievalRequest request) {
    return request.topK();
  }

  @Nullable
  @Override
  public String getRetrievalQueryText(SpringAiRetrievalRequest request) {
    return request.queryText();
  }

  @Nullable
  @Override
  public Value<?> getRetrievalDocuments(
      SpringAiRetrievalRequest request, @Nullable List<Document> documents) {
    if (documents == null) {
      return null;
    }
    List<Value<?>> values = new ArrayList<>(documents.size());
    for (Document document : documents) {
      KeyValue id = KeyValue.of("id", Value.of(document.getId()));
      Double score = document.getScore();
      values.add(
          score == null ? Value.of(id) : Value.of(id, KeyValue.of("score", Value.of(score))));
    }
    return Value.of(values);
  }
}
