/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.genai;

import com.google.errorprone.annotations.CanIgnoreReturnValue;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;

/** A builder of {@link GenAiToolAttributesExtractor}. */
public final class GenAiToolAttributesExtractorBuilder<REQUEST, RESPONSE> {

  private final GenAiToolAttributesGetter<REQUEST, RESPONSE> getter;
  private boolean captureMessageContent;

  GenAiToolAttributesExtractorBuilder(GenAiToolAttributesGetter<REQUEST, RESPONSE> getter) {
    this.getter = getter;
  }

  /**
   * Configures whether opt-in tool call content attributes ({@code gen_ai.tool.call.arguments} and
   * {@code gen_ai.tool.call.result}) are captured on spans. Disabled by default.
   */
  @CanIgnoreReturnValue
  public GenAiToolAttributesExtractorBuilder<REQUEST, RESPONSE> setCaptureMessageContent(
      boolean captureMessageContent) {
    this.captureMessageContent = captureMessageContent;
    return this;
  }

  /** Returns a new {@link GenAiToolAttributesExtractor} with the configured settings. */
  public AttributesExtractor<REQUEST, RESPONSE> build() {
    return new GenAiToolAttributesExtractor<>(getter, captureMessageContent);
  }
}
