/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.genai;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.instrumentation.api.instrumenter.SpanNameExtractor;
import org.junit.jupiter.api.Test;

class GenAiRetrievalSpanNameExtractorTest {

  @Test
  void defaultOperationName() {
    GenAiRetrievalAttributesGetter<String, Void> getter =
        new GenAiRetrievalAttributesGetter<String, Void>() {};
    SpanNameExtractor<String> extractor = GenAiRetrievalSpanNameExtractor.create(getter);

    assertThat(extractor.extract("query")).isEqualTo("retrieval");
  }
}
