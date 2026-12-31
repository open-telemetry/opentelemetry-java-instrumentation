/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.genai;

import com.google.errorprone.annotations.CanIgnoreReturnValue;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;

/** A builder of {@link GenAiAgentAttributesExtractor}. */
public final class GenAiAgentAttributesExtractorBuilder<REQUEST, RESPONSE> {

  private final GenAiAgentAttributesGetter<REQUEST, RESPONSE> getter;
  private boolean captureMessageContent;

  GenAiAgentAttributesExtractorBuilder(GenAiAgentAttributesGetter<REQUEST, RESPONSE> getter) {
    this.getter = getter;
  }

  /**
   * Configures whether opt-in message content attributes ({@code gen_ai.input.messages}, {@code
   * gen_ai.output.messages}, and {@code gen_ai.system_instructions}) are captured on spans.
   * Disabled by default.
   */
  @CanIgnoreReturnValue
  public GenAiAgentAttributesExtractorBuilder<REQUEST, RESPONSE> setCaptureMessageContent(
      boolean captureMessageContent) {
    this.captureMessageContent = captureMessageContent;
    return this;
  }

  /** Returns a new {@link GenAiAgentAttributesExtractor} with the configured settings. */
  public AttributesExtractor<REQUEST, RESPONSE> build() {
    return new GenAiAgentAttributesExtractor<>(getter, captureMessageContent);
  }
}
