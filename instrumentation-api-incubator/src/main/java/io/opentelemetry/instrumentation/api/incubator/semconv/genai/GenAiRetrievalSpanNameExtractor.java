/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.genai;

import static java.util.Objects.requireNonNull;

import io.opentelemetry.instrumentation.api.instrumenter.SpanNameExtractor;

/** A {@link SpanNameExtractor} for GenAI retrieval operations. */
public final class GenAiRetrievalSpanNameExtractor<REQUEST> implements SpanNameExtractor<REQUEST> {

  /**
   * Returns a {@link SpanNameExtractor} that constructs the span name as {@code
   * <gen_ai.operation.name>} (which defaults to {@code "retrieval"}).
   */
  public static <REQUEST> SpanNameExtractor<REQUEST> create(
      GenAiRetrievalAttributesGetter<REQUEST, ?> attributesGetter) {
    return new GenAiRetrievalSpanNameExtractor<>(
        requireNonNull(attributesGetter, "attributesGetter"));
  }

  private final GenAiRetrievalAttributesGetter<REQUEST, ?> getter;

  private GenAiRetrievalSpanNameExtractor(GenAiRetrievalAttributesGetter<REQUEST, ?> getter) {
    this.getter = getter;
  }

  @Override
  public String extract(REQUEST request) {
    return getter.getOperationName(request);
  }
}
