/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import static io.opentelemetry.instrumentation.api.incubator.semconv.genai.internal.GenAiExceptionEventExtractors.setGenAiClientExceptionEventExtractor;

import com.google.errorprone.annotations.CanIgnoreReturnValue;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.embeddings.CreateEmbeddingResponse;
import com.openai.models.embeddings.EmbeddingCreateParams;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.logs.Logger;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiAttributesExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiClientMetrics;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiSpanNameExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.internal.GenAiSchemaUrls;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.instrumenter.InstrumenterBuilder;
import io.opentelemetry.instrumentation.api.instrumenter.SpanKindExtractor;

/** A builder of {@link OpenAITelemetry}. */
@SuppressWarnings("IdentifierName") // Want to match library's convention
public final class OpenAITelemetryBuilder {
  // visible for testing
  static final String INSTRUMENTATION_NAME = "io.opentelemetry.openai-java-1.1";

  private final OpenTelemetry openTelemetry;

  private boolean captureMessageContent;

  OpenAITelemetryBuilder(OpenTelemetry openTelemetry) {
    this.openTelemetry = openTelemetry;
  }

  /**
   * Sets whether emitted log events include full content of user and assistant messages.
   *
   * <p>Note that full content can have data privacy and size concerns and care should be taken when
   * enabling this.
   */
  @CanIgnoreReturnValue
  public OpenAITelemetryBuilder setCaptureMessageContent(boolean captureMessageContent) {
    this.captureMessageContent = captureMessageContent;
    return this;
  }

  /**
   * Returns a new {@link OpenAITelemetry} with the settings of this {@link OpenAITelemetryBuilder}.
   */
  public OpenAITelemetry build() {
    ChatAttributesGetter chatAttributesGetter = new ChatAttributesGetter();
    InstrumenterBuilder<ChatCompletionRequest, ChatCompletion> chatBuilder =
        Instrumenter.<ChatCompletionRequest, ChatCompletion>builder(
                openTelemetry,
                INSTRUMENTATION_NAME,
                GenAiSpanNameExtractor.create(chatAttributesGetter))
            .setSchemaUrl(GenAiSchemaUrls.SCHEMA_URL)
            .addAttributesExtractor(GenAiAttributesExtractor.create(chatAttributesGetter))
            .addOperationMetrics(GenAiClientMetrics.get());
    setGenAiClientExceptionEventExtractor(chatBuilder);
    Instrumenter<ChatCompletionRequest, ChatCompletion> chatInstrumenter =
        chatBuilder.buildInstrumenter(SpanKindExtractor.alwaysClient());

    EmbeddingAttributesGetter embeddingAttributesGetter = new EmbeddingAttributesGetter();
    InstrumenterBuilder<EmbeddingCreateParams, CreateEmbeddingResponse> embeddingsBuilder =
        Instrumenter.<EmbeddingCreateParams, CreateEmbeddingResponse>builder(
                openTelemetry,
                INSTRUMENTATION_NAME,
                GenAiSpanNameExtractor.create(embeddingAttributesGetter))
            .setSchemaUrl(GenAiSchemaUrls.SCHEMA_URL)
            .addAttributesExtractor(GenAiAttributesExtractor.create(embeddingAttributesGetter))
            .addOperationMetrics(GenAiClientMetrics.get());
    setGenAiClientExceptionEventExtractor(embeddingsBuilder);
    Instrumenter<EmbeddingCreateParams, CreateEmbeddingResponse> embeddingsInstrumenter =
        embeddingsBuilder.buildInstrumenter(SpanKindExtractor.alwaysClient());

    ResponsesAttributesGetter responsesAttributesGetter = new ResponsesAttributesGetter();
    InstrumenterBuilder<ResponseCreateRequest, ResponsesResult> responsesBuilder =
        Instrumenter.<ResponseCreateRequest, ResponsesResult>builder(
                openTelemetry,
                INSTRUMENTATION_NAME,
                GenAiSpanNameExtractor.create(responsesAttributesGetter))
            .setSchemaUrl(GenAiSchemaUrls.SCHEMA_URL)
            .addAttributesExtractor(GenAiAttributesExtractor.create(responsesAttributesGetter))
            .setSpanStatusExtractor(new ResponsesSpanStatusExtractor(responsesAttributesGetter))
            .addOperationMetrics(GenAiClientMetrics.get());
    setGenAiClientExceptionEventExtractor(responsesBuilder);
    Instrumenter<ResponseCreateRequest, ResponsesResult> responsesInstrumenter =
        responsesBuilder.buildInstrumenter(SpanKindExtractor.alwaysClient());

    Logger eventLogger =
        openTelemetry
            .getLogsBridge()
            .loggerBuilder(INSTRUMENTATION_NAME)
            .setSchemaUrl(GenAiSchemaUrls.SCHEMA_URL)
            .build();
    return new OpenAITelemetry(
        chatInstrumenter,
        embeddingsInstrumenter,
        responsesInstrumenter,
        eventLogger,
        captureMessageContent);
  }
}
