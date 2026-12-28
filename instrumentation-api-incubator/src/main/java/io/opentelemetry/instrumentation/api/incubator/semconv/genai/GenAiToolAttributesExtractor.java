/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.genai;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.api.common.AttributeKey.valueKey;
import static io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiAttributesExtractor.GEN_AI_OPERATION_NAME;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static java.util.Objects.requireNonNull;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.api.common.Value;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import javax.annotation.Nullable;

/**
 * Extractor of GenAI tool attributes for {@code execute_tool} spans.
 *
 * <p>This class delegates to a type-specific {@link GenAiToolAttributesGetter} for individual
 * attribute extraction from request/response objects.
 */
public final class GenAiToolAttributesExtractor<REQUEST, RESPONSE>
    implements AttributesExtractor<REQUEST, RESPONSE> {

  // copied from GenAiIncubatingAttributes
  static final AttributeKey<String> GEN_AI_AGENT_NAME = stringKey("gen_ai.agent.name");
  private static final AttributeKey<String> GEN_AI_CONVERSATION_ID =
      stringKey("gen_ai.conversation.id");
  private static final AttributeKey<String> GEN_AI_TOOL_CALL_ID = stringKey("gen_ai.tool.call.id");
  private static final AttributeKey<String> GEN_AI_TOOL_DESCRIPTION =
      stringKey("gen_ai.tool.description");
  static final AttributeKey<String> GEN_AI_TOOL_NAME = stringKey("gen_ai.tool.name");
  static final AttributeKey<String> GEN_AI_TOOL_TYPE = stringKey("gen_ai.tool.type");

  private static final AttributeKey<Value<?>> GEN_AI_TOOL_CALL_ARGUMENTS =
      valueKey("gen_ai.tool.call.arguments");
  private static final AttributeKey<Value<?>> GEN_AI_TOOL_CALL_RESULT =
      valueKey("gen_ai.tool.call.result");

  /** Creates the GenAI tool attributes extractor with default configuration. */
  public static <REQUEST, RESPONSE> AttributesExtractor<REQUEST, RESPONSE> create(
      GenAiToolAttributesGetter<REQUEST, RESPONSE> attributesGetter) {
    return builder(attributesGetter).build();
  }

  /**
   * Returns a new {@link GenAiToolAttributesExtractorBuilder} that can be used to configure the
   * GenAI tool attributes extractor.
   */
  public static <REQUEST, RESPONSE> GenAiToolAttributesExtractorBuilder<REQUEST, RESPONSE> builder(
      GenAiToolAttributesGetter<REQUEST, RESPONSE> attributesGetter) {
    return new GenAiToolAttributesExtractorBuilder<>(
        requireNonNull(attributesGetter, "attributesGetter"));
  }

  private final GenAiToolAttributesGetter<REQUEST, RESPONSE> getter;
  private final boolean captureMessageContent;

  GenAiToolAttributesExtractor(
      GenAiToolAttributesGetter<REQUEST, RESPONSE> getter, boolean captureMessageContent) {
    this.getter = getter;
    this.captureMessageContent = captureMessageContent;
  }

  @Override
  public void onStart(AttributesBuilder attributes, Context parentContext, REQUEST request) {
    attributes.put(GEN_AI_OPERATION_NAME, getter.getOperationName(request));
    attributes.put(GEN_AI_TOOL_NAME, getter.getToolName(request));
    attributes.put(GEN_AI_TOOL_DESCRIPTION, getter.getToolDescription(request));
    attributes.put(GEN_AI_TOOL_TYPE, getter.getToolType(request));
    attributes.put(GEN_AI_AGENT_NAME, getter.getAgentName(request));
    attributes.put(GEN_AI_CONVERSATION_ID, getter.getConversationId(request));
    if (captureMessageContent) {
      attributes.put(GEN_AI_TOOL_CALL_ARGUMENTS, getter.getToolCallArguments(request));
    }
  }

  @Override
  public void onEnd(
      AttributesBuilder attributes,
      Context context,
      REQUEST request,
      @Nullable RESPONSE response,
      @Nullable Throwable error) {
    attributes.put(GEN_AI_TOOL_CALL_ID, getter.getToolCallId(request, response));
    if (captureMessageContent) {
      attributes.put(GEN_AI_TOOL_CALL_RESULT, getter.getToolCallResult(request, response));
    }
    attributes.put(ERROR_TYPE, getter.getErrorType(request, response, error));
  }
}
