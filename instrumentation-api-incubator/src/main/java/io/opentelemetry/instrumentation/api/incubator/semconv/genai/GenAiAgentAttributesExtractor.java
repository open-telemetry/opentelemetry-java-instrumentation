/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.genai;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.api.common.AttributeKey.valueKey;
import static io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiAttributesExtractor.GEN_AI_OPERATION_NAME;
import static io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiAttributesExtractor.GEN_AI_PROVIDER_NAME;
import static io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiAttributesExtractor.GEN_AI_REQUEST_MODEL;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static java.util.Objects.requireNonNull;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.api.common.Value;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import javax.annotation.Nullable;

/**
 * Extractor of GenAI agent attributes for {@code invoke_agent} and {@code create_agent} spans.
 *
 * <p>This class delegates to a type-specific {@link GenAiAgentAttributesGetter} for individual
 * attribute extraction from request/response objects.
 */
public final class GenAiAgentAttributesExtractor<REQUEST, RESPONSE>
    implements AttributesExtractor<REQUEST, RESPONSE> {

  // copied from GenAiIncubatingAttributes
  private static final AttributeKey<String> GEN_AI_AGENT_DESCRIPTION =
      stringKey("gen_ai.agent.description");
  private static final AttributeKey<String> GEN_AI_AGENT_ID = stringKey("gen_ai.agent.id");
  static final AttributeKey<String> GEN_AI_AGENT_NAME = stringKey("gen_ai.agent.name");
  private static final AttributeKey<String> GEN_AI_AGENT_VERSION =
      stringKey("gen_ai.agent.version");
  private static final AttributeKey<String> GEN_AI_CONVERSATION_ID =
      stringKey("gen_ai.conversation.id");
  private static final AttributeKey<String> GEN_AI_DATA_SOURCE_ID =
      stringKey("gen_ai.data_source.id");

  private static final AttributeKey<Value<?>> GEN_AI_INPUT_MESSAGES =
      valueKey("gen_ai.input.messages");
  private static final AttributeKey<Value<?>> GEN_AI_OUTPUT_MESSAGES =
      valueKey("gen_ai.output.messages");
  private static final AttributeKey<Value<?>> GEN_AI_SYSTEM_INSTRUCTIONS =
      valueKey("gen_ai.system_instructions");

  /** Creates the GenAI agent attributes extractor with default configuration. */
  public static <REQUEST, RESPONSE> AttributesExtractor<REQUEST, RESPONSE> create(
      GenAiAgentAttributesGetter<REQUEST, RESPONSE> attributesGetter) {
    return builder(attributesGetter).build();
  }

  /**
   * Returns a new {@link GenAiAgentAttributesExtractorBuilder} that can be used to configure the
   * GenAI agent attributes extractor.
   */
  public static <REQUEST, RESPONSE> GenAiAgentAttributesExtractorBuilder<REQUEST, RESPONSE> builder(
      GenAiAgentAttributesGetter<REQUEST, RESPONSE> attributesGetter) {
    return new GenAiAgentAttributesExtractorBuilder<>(
        requireNonNull(attributesGetter, "attributesGetter"));
  }

  private final GenAiAgentAttributesGetter<REQUEST, RESPONSE> getter;
  private final boolean captureMessageContent;

  GenAiAgentAttributesExtractor(
      GenAiAgentAttributesGetter<REQUEST, RESPONSE> getter, boolean captureMessageContent) {
    this.getter = getter;
    this.captureMessageContent = captureMessageContent;
  }

  @Override
  public void onStart(AttributesBuilder attributes, Context parentContext, REQUEST request) {
    attributes.put(GEN_AI_OPERATION_NAME, getter.getOperationName(request));
    attributes.put(GEN_AI_PROVIDER_NAME, getter.getProviderName(request));
    attributes.put(GEN_AI_AGENT_ID, getter.getAgentId(request));
    attributes.put(GEN_AI_AGENT_NAME, getter.getAgentName(request));
    attributes.put(GEN_AI_AGENT_DESCRIPTION, getter.getAgentDescription(request));
    attributes.put(GEN_AI_AGENT_VERSION, getter.getAgentVersion(request));
    attributes.put(GEN_AI_CONVERSATION_ID, getter.getConversationId(request));
    attributes.put(GEN_AI_DATA_SOURCE_ID, getter.getDataSourceId(request));
    attributes.put(GEN_AI_REQUEST_MODEL, getter.getRequestModel(request));
    if (captureMessageContent) {
      attributes.put(GEN_AI_INPUT_MESSAGES, getter.getInputMessages(request));
      attributes.put(GEN_AI_SYSTEM_INSTRUCTIONS, getter.getSystemInstructions(request));
    }
  }

  @Override
  public void onEnd(
      AttributesBuilder attributes,
      Context context,
      REQUEST request,
      @Nullable RESPONSE response,
      @Nullable Throwable error) {
    if (captureMessageContent) {
      attributes.put(GEN_AI_OUTPUT_MESSAGES, getter.getOutputMessages(request, response));
    }
    attributes.put(ERROR_TYPE, getter.getErrorType(request, response, error));
  }
}
