/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.genai;

import io.opentelemetry.api.common.Value;
import javax.annotation.Nullable;

/**
 * An interface for getting GenAI tool execution attributes (used by {@code execute_tool}
 * operations).
 *
 * <p>Instrumentation authors will create implementations of this interface for their specific
 * library/framework. It will be used by {@link GenAiToolAttributesExtractor} to obtain the various
 * GenAI tool attributes in a type-generic way.
 */
public interface GenAiToolAttributesGetter<REQUEST, RESPONSE>
    extends GenAiOperationAttributesGetter<REQUEST, RESPONSE> {

  @Override
  default String getOperationName(REQUEST request) {
    return "execute_tool";
  }

  /** Returns the value of {@code gen_ai.tool.name}. */
  @Nullable
  String getToolName(REQUEST request);

  /** Returns the value of {@code gen_ai.tool.description}. */
  @Nullable
  default String getToolDescription(REQUEST request) {
    return null;
  }

  /**
   * Returns the value of {@code gen_ai.tool.type} (e.g. {@code function}, {@code extension}, {@code
   * datastore}).
   */
  @Nullable
  default String getToolType(REQUEST request) {
    return null;
  }

  /** Returns the value of {@code gen_ai.tool.call.id}. */
  @Nullable
  default String getToolCallId(REQUEST request, @Nullable RESPONSE response) {
    return null;
  }

  /** Returns the value of {@code gen_ai.agent.name} when the tool is executed by an agent. */
  @Nullable
  default String getAgentName(REQUEST request) {
    return null;
  }

  /** Returns the value of {@code gen_ai.conversation.id} if available. */
  @Nullable
  default String getConversationId(REQUEST request) {
    return null;
  }

  /**
   * Returns the opt-in structured value of {@code gen_ai.tool.call.arguments}. Only called when
   * message content capture is enabled.
   */
  @Nullable
  default Value<?> getToolCallArguments(REQUEST request) {
    return null;
  }

  /**
   * Returns the opt-in structured value of {@code gen_ai.tool.call.result}. Only called when
   * message content capture is enabled.
   */
  @Nullable
  default Value<?> getToolCallResult(REQUEST request, @Nullable RESPONSE response) {
    return null;
  }

  /**
   * Returns the operation target used to build the span name. Defaults to the tool name.
   *
   * <p>Per spec, the {@code execute_tool} span name is {@code execute_tool <gen_ai.tool.name>}.
   */
  @Override
  @Nullable
  default String getOperationTarget(REQUEST request) {
    return getToolName(request);
  }
}
