/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.genai;

import static io.opentelemetry.api.common.AttributeKey.booleanKey;
import static io.opentelemetry.api.common.AttributeKey.doubleKey;
import static io.opentelemetry.api.common.AttributeKey.longKey;
import static io.opentelemetry.api.common.AttributeKey.stringArrayKey;
import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import io.opentelemetry.instrumentation.api.internal.SpanKey;
import io.opentelemetry.instrumentation.api.internal.SpanKeyProvider;
import java.util.List;
import javax.annotation.Nullable;

/**
 * Extractor of <a href="https://opentelemetry.io/docs/specs/semconv/gen-ai/gen-ai-spans/">GenAI
 * attributes</a>.
 *
 * <p>This class delegates to a type-specific {@link GenAiAttributesGetter} for individual attribute
 * extraction from request/response objects.
 */
public final class GenAiAttributesExtractor<REQUEST, RESPONSE>
    implements AttributesExtractor<REQUEST, RESPONSE>, SpanKeyProvider {

  // copied from GenAiIncubatingAttributes
  static final AttributeKey<String> GEN_AI_OPERATION_NAME = stringKey("gen_ai.operation.name");
  private static final AttributeKey<String> GEN_AI_OUTPUT_TYPE = stringKey("gen_ai.output.type");
  private static final AttributeKey<List<String>> GEN_AI_REQUEST_ENCODING_FORMATS =
      stringArrayKey("gen_ai.request.encoding_formats");
  private static final AttributeKey<Double> GEN_AI_REQUEST_FREQUENCY_PENALTY =
      doubleKey("gen_ai.request.frequency_penalty");
  private static final AttributeKey<Long> GEN_AI_REQUEST_CHOICE_COUNT =
      longKey("gen_ai.request.choice.count");
  private static final AttributeKey<Long> GEN_AI_REQUEST_MAX_TOKENS =
      longKey("gen_ai.request.max_tokens");
  static final AttributeKey<String> GEN_AI_REQUEST_MODEL = stringKey("gen_ai.request.model");
  private static final AttributeKey<Double> GEN_AI_REQUEST_PRESENCE_PENALTY =
      doubleKey("gen_ai.request.presence_penalty");
  private static final AttributeKey<Long> GEN_AI_REQUEST_SEED = longKey("gen_ai.request.seed");
  private static final AttributeKey<List<String>> GEN_AI_REQUEST_STOP_SEQUENCES =
      stringArrayKey("gen_ai.request.stop_sequences");
  private static final AttributeKey<Boolean> GEN_AI_REQUEST_STREAM =
      booleanKey("gen_ai.request.stream");
  private static final AttributeKey<Double> GEN_AI_REQUEST_TEMPERATURE =
      doubleKey("gen_ai.request.temperature");
  private static final AttributeKey<Double> GEN_AI_REQUEST_TOP_K =
      doubleKey("gen_ai.request.top_k");
  private static final AttributeKey<Double> GEN_AI_REQUEST_TOP_P =
      doubleKey("gen_ai.request.top_p");
  private static final AttributeKey<List<String>> GEN_AI_RESPONSE_FINISH_REASONS =
      stringArrayKey("gen_ai.response.finish_reasons");
  private static final AttributeKey<String> GEN_AI_RESPONSE_ID = stringKey("gen_ai.response.id");
  static final AttributeKey<String> GEN_AI_RESPONSE_MODEL = stringKey("gen_ai.response.model");
  static final AttributeKey<String> GEN_AI_PROVIDER_NAME = stringKey("gen_ai.provider.name");
  static final AttributeKey<Long> GEN_AI_USAGE_INPUT_TOKENS = longKey("gen_ai.usage.input_tokens");
  static final AttributeKey<Long> GEN_AI_USAGE_CACHE_READ_INPUT_TOKENS =
      longKey("gen_ai.usage.cache_read.input_tokens");
  static final AttributeKey<Long> GEN_AI_USAGE_CACHE_CREATION_INPUT_TOKENS =
      longKey("gen_ai.usage.cache_creation.input_tokens");
  static final AttributeKey<Long> GEN_AI_USAGE_OUTPUT_TOKENS =
      longKey("gen_ai.usage.output_tokens");
  static final AttributeKey<Long> GEN_AI_USAGE_REASONING_OUTPUT_TOKENS =
      longKey("gen_ai.usage.reasoning.output_tokens");

  private static final AttributeKey<String> GEN_AI_REQUEST_PREVIOUS_RESPONSE_ID =
      stringKey("gen_ai.request.previous_response.id");
  private static final AttributeKey<String> GEN_AI_REQUEST_REASONING_LEVEL =
      stringKey("gen_ai.request.reasoning.level");

  /** Creates the GenAI attributes extractor. */
  public static <REQUEST, RESPONSE> AttributesExtractor<REQUEST, RESPONSE> create(
      GenAiAttributesGetter<REQUEST, RESPONSE> attributesGetter) {
    return new GenAiAttributesExtractor<>(attributesGetter);
  }

  private final GenAiAttributesGetter<REQUEST, RESPONSE> getter;

  private GenAiAttributesExtractor(GenAiAttributesGetter<REQUEST, RESPONSE> getter) {
    this.getter = getter;
  }

  @Override
  public void onStart(AttributesBuilder attributes, Context parentContext, REQUEST request) {
    attributes.put(GEN_AI_OPERATION_NAME, getter.getOperationName(request));
    attributes.put(GEN_AI_PROVIDER_NAME, getter.getSystem(request));
    attributes.put(GEN_AI_REQUEST_MODEL, getter.getRequestModel(request));
    if (getter.isRequestStreaming(request)) {
      attributes.put(GEN_AI_REQUEST_STREAM, true);
    }
    Long choiceCount = getter.getRequestChoiceCount(request);
    if (choiceCount != null && choiceCount != 1) {
      attributes.put(GEN_AI_REQUEST_CHOICE_COUNT, choiceCount);
    }
    attributes.put(GEN_AI_REQUEST_SEED, getter.getRequestSeed(request));
    attributes.put(GEN_AI_REQUEST_ENCODING_FORMATS, getter.getRequestEncodingFormats(request));
    attributes.put(GEN_AI_REQUEST_FREQUENCY_PENALTY, getter.getRequestFrequencyPenalty(request));
    attributes.put(GEN_AI_REQUEST_MAX_TOKENS, getter.getRequestMaxTokens(request));
    attributes.put(GEN_AI_REQUEST_PRESENCE_PENALTY, getter.getRequestPresencePenalty(request));
    attributes.put(GEN_AI_REQUEST_STOP_SEQUENCES, getter.getRequestStopSequences(request));
    attributes.put(GEN_AI_REQUEST_TEMPERATURE, getter.getRequestTemperature(request));
    attributes.put(GEN_AI_REQUEST_TOP_K, getter.getRequestTopK(request));
    attributes.put(GEN_AI_REQUEST_TOP_P, getter.getRequestTopP(request));
    attributes.put(GEN_AI_OUTPUT_TYPE, getter.getOutputType(request));
    attributes.put(
        GEN_AI_REQUEST_PREVIOUS_RESPONSE_ID, getter.getRequestPreviousResponseId(request));
    attributes.put(GEN_AI_REQUEST_REASONING_LEVEL, getter.getRequestReasoningLevel(request));
  }

  @Override
  public void onEnd(
      AttributesBuilder attributes,
      Context context,
      REQUEST request,
      @Nullable RESPONSE response,
      @Nullable Throwable error) {
    List<String> finishReasons = getter.getResponseFinishReasons(request, response);
    if (finishReasons != null && !finishReasons.isEmpty()) {
      attributes.put(GEN_AI_RESPONSE_FINISH_REASONS, finishReasons);
    }
    attributes.put(GEN_AI_RESPONSE_ID, getter.getResponseId(request, response));
    attributes.put(GEN_AI_RESPONSE_MODEL, getter.getResponseModel(request, response));
    attributes.put(GEN_AI_USAGE_INPUT_TOKENS, getter.getUsageInputTokens(request, response));
    attributes.put(
        GEN_AI_USAGE_CACHE_READ_INPUT_TOKENS,
        getter.getUsageCacheReadInputTokens(request, response));
    attributes.put(
        GEN_AI_USAGE_CACHE_CREATION_INPUT_TOKENS,
        getter.getUsageCacheCreationInputTokens(request, response));
    attributes.put(GEN_AI_USAGE_OUTPUT_TOKENS, getter.getUsageOutputTokens(request, response));
    attributes.put(
        GEN_AI_USAGE_REASONING_OUTPUT_TOKENS,
        getter.getUsageReasoningOutputTokens(request, response));
    attributes.put(ERROR_TYPE, getter.getErrorType(request, response, error));
  }

  /**
   * This method is internal and is hence not for public use. Its API is unstable and can change at
   * any time.
   */
  @Override
  public SpanKey internalGetSpanKey() {
    return SpanKey.GEN_AI_CLIENT;
  }
}
