/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.genai;

import io.opentelemetry.api.common.Value;
import javax.annotation.Nullable;

/**
 * An interface for getting GenAI agent attributes (used by {@code invoke_agent} and {@code
 * create_agent} operations).
 *
 * <p>Instrumentation authors will create implementations of this interface for their specific
 * library/framework. It will be used by {@link GenAiAgentAttributesExtractor} and {@link
 * GenAiAgentSpanNameExtractor} to obtain GenAI agent attributes in a type-generic way.
 */
public interface GenAiAgentAttributesGetter<REQUEST, RESPONSE> {

  /** Returns the value of {@code gen_ai.operation.name}. Defaults to {@code invoke_agent}. */
  default String getOperationName(REQUEST request) {
    return "invoke_agent";
  }

  /**
   * Returns the value of {@code gen_ai.provider.name} (required for remote agent client spans, e.g.
   * {@code aws.bedrock} or {@code openai}).
   */
  @Nullable
  default String getProviderName(REQUEST request) {
    return null;
  }

  /** Returns the stable unique identifier of the agent ({@code gen_ai.agent.id}). */
  @Nullable
  default String getAgentId(REQUEST request) {
    return null;
  }

  /** Returns the human-readable name of the agent ({@code gen_ai.agent.name}). */
  @Nullable
  default String getAgentName(REQUEST request) {
    return null;
  }

  /** Returns the free-form description of the agent ({@code gen_ai.agent.description}). */
  @Nullable
  default String getAgentDescription(REQUEST request) {
    return null;
  }

  /** Returns the version of the agent ({@code gen_ai.agent.version}). */
  @Nullable
  default String getAgentVersion(REQUEST request) {
    return null;
  }

  /** Returns the unique conversation/session identifier ({@code gen_ai.conversation.id}). */
  @Nullable
  default String getConversationId(REQUEST request) {
    return null;
  }

  /** Returns the data source identifier ({@code gen_ai.data_source.id}). */
  @Nullable
  default String getDataSourceId(REQUEST request) {
    return null;
  }

  /** Returns the model name configured for the agent ({@code gen_ai.request.model}). */
  @Nullable
  default String getRequestModel(REQUEST request) {
    return null;
  }

  /**
   * Returns the opt-in structured value of {@code gen_ai.input.messages}. Only called when message
   * content capture is enabled.
   */
  @Nullable
  default Value<?> getInputMessages(REQUEST request) {
    return null;
  }

  /**
   * Returns the opt-in structured value of {@code gen_ai.output.messages}. Only called when message
   * content capture is enabled.
   */
  @Nullable
  default Value<?> getOutputMessages(REQUEST request, @Nullable RESPONSE response) {
    return null;
  }

  /**
   * Returns the opt-in structured value of {@code gen_ai.system_instructions}. Only called when
   * message content capture is enabled.
   */
  @Nullable
  default Value<?> getSystemInstructions(REQUEST request) {
    return null;
  }

  /**
   * Returns the {@code error.type} value for the operation.
   *
   * <p>The default implementation returns the exception class name, or {@code null} if there is no
   * exception.
   */
  @Nullable
  default String getErrorType(
      REQUEST request, @Nullable RESPONSE response, @Nullable Throwable error) {
    return error == null ? null : error.getClass().getName();
  }
}
