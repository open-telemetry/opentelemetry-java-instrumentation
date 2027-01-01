/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.genai;

import com.google.errorprone.annotations.CanIgnoreReturnValue;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;

/** A builder of {@link GenAiRetrievalAttributesExtractor}. */
public final class GenAiRetrievalAttributesExtractorBuilder<REQUEST, RESPONSE> {

  private final GenAiRetrievalAttributesGetter<REQUEST, RESPONSE> getter;
  private boolean captureMessageContent;

  GenAiRetrievalAttributesExtractorBuilder(
      GenAiRetrievalAttributesGetter<REQUEST, RESPONSE> getter) {
    this.getter = getter;
  }

  /**
   * Configures whether opt-in retrieval content attributes ({@code gen_ai.retrieval.query.text} and
   * {@code gen_ai.retrieval.documents}) are captured on spans. Disabled by default.
   */
  @CanIgnoreReturnValue
  public GenAiRetrievalAttributesExtractorBuilder<REQUEST, RESPONSE> setCaptureMessageContent(
      boolean captureMessageContent) {
    this.captureMessageContent = captureMessageContent;
    return this;
  }

  /** Returns a new {@link GenAiRetrievalAttributesExtractor} with the configured settings. */
  public AttributesExtractor<REQUEST, RESPONSE> build() {
    return new GenAiRetrievalAttributesExtractor<>(getter, captureMessageContent);
  }
}
