/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.instrumentation.api.incubator.semconv.genai.internal.GenAiExceptionEventExtractors.setGenAiClientExceptionEventExtractor;
import static io.opentelemetry.instrumentation.api.incubator.semconv.genai.internal.GenAiExceptionEventExtractors.setGenAiClientInferenceExceptionEventExtractor;

import com.google.errorprone.annotations.CanIgnoreReturnValue;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.embeddings.CreateEmbeddingResponse;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.logs.Logger;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiAttributesExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiClientMetrics;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiSpanNameExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.internal.GenAiSchemaUrls;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.instrumenter.InstrumenterBuilder;
import io.opentelemetry.instrumentation.api.instrumenter.SpanKindExtractor;
import io.opentelemetry.instrumentation.api.semconv.network.ServerAttributesExtractor;

/** A builder of {@link OpenAITelemetry}. */
@SuppressWarnings("IdentifierName") // Want to match library's convention
public final class OpenAITelemetryBuilder {
  // visible for testing
  static final String INSTRUMENTATION_NAME = "io.opentelemetry.openai-java-1.1";

  // copied from OpenaiIncubatingAttributes
  private static final AttributeKey<String> OPENAI_API_TYPE = stringKey("openai.api.type");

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
    AttributesExtractor<OpenAiRequest, Object> serverAttributesExtractor =
        ServerAttributesExtractor.create(new OpenAiServerAttributesGetter());

    ChatAttributesGetter chatAttributesGetter = new ChatAttributesGetter();
    InstrumenterBuilder<ChatCompletionRequest, ChatCompletion> chatBuilder =
        Instrumenter.<ChatCompletionRequest, ChatCompletion>builder(
                openTelemetry,
                INSTRUMENTATION_NAME,
                GenAiSpanNameExtractor.create(chatAttributesGetter))
            .setSchemaUrl(GenAiSchemaUrls.SCHEMA_URL)
            .addAttributesExtractor(GenAiAttributesExtractor.create(chatAttributesGetter))
            .addAttributesExtractor(
                AttributesExtractor.constant(OPENAI_API_TYPE, "chat_completions"))
            .addAttributesExtractor(serverAttributesExtractor)
            .addOperationMetrics(GenAiClientMetrics.get());
    setGenAiClientInferenceExceptionEventExtractor(chatBuilder);
    Instrumenter<ChatCompletionRequest, ChatCompletion> chatInstrumenter =
        chatBuilder.buildInstrumenter(SpanKindExtractor.alwaysClient());

    EmbeddingAttributesGetter embeddingAttributesGetter = new EmbeddingAttributesGetter();
    InstrumenterBuilder<EmbeddingRequest, CreateEmbeddingResponse> embeddingsBuilder =
        Instrumenter.<EmbeddingRequest, CreateEmbeddingResponse>builder(
                openTelemetry,
                INSTRUMENTATION_NAME,
                GenAiSpanNameExtractor.create(embeddingAttributesGetter))
            .setSchemaUrl(GenAiSchemaUrls.SCHEMA_URL)
            .addAttributesExtractor(GenAiAttributesExtractor.create(embeddingAttributesGetter))
            .addAttributesExtractor(serverAttributesExtractor)
            .addOperationMetrics(GenAiClientMetrics.get());
    setGenAiClientExceptionEventExtractor(embeddingsBuilder);
    Instrumenter<EmbeddingRequest, CreateEmbeddingResponse> embeddingsInstrumenter =
        embeddingsBuilder.buildInstrumenter(SpanKindExtractor.alwaysClient());

    ResponsesAttributesGetter responsesAttributesGetter = new ResponsesAttributesGetter();
    InstrumenterBuilder<ResponseCreateRequest, OpenAiResponse> responsesBuilder =
        Instrumenter.<ResponseCreateRequest, OpenAiResponse>builder(
                openTelemetry,
                INSTRUMENTATION_NAME,
                GenAiSpanNameExtractor.create(responsesAttributesGetter))
            .setSchemaUrl(GenAiSchemaUrls.SCHEMA_URL)
            .addAttributesExtractor(GenAiAttributesExtractor.create(responsesAttributesGetter))
            .addAttributesExtractor(AttributesExtractor.constant(OPENAI_API_TYPE, "responses"))
            .addAttributesExtractor(serverAttributesExtractor)
            .setSpanStatusExtractor(new ResponsesSpanStatusExtractor())
            .addOperationMetrics(GenAiClientMetrics.get());
    setGenAiClientInferenceExceptionEventExtractor(responsesBuilder);
    Instrumenter<ResponseCreateRequest, OpenAiResponse> responsesInstrumenter =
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
