/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0;

import javax.annotation.Nullable;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

class SpringAiToolRequest {
  @Nullable private final String toolName;
  @Nullable private final String toolDescription;
  @Nullable private final String toolInput;

  static SpringAiToolRequest create(ToolCallback toolCallback, @Nullable String toolInput) {
    ToolDefinition definition = toolCallback.getToolDefinition();
    String name = definition == null ? null : nonEmpty(definition.name());
    String description = definition == null ? null : nonEmpty(definition.description());
    return new SpringAiToolRequest(name, description, toolInput);
  }

  private SpringAiToolRequest(
      @Nullable String toolName, @Nullable String toolDescription, @Nullable String toolInput) {
    this.toolName = toolName;
    this.toolDescription = toolDescription;
    this.toolInput = toolInput;
  }

  @Nullable
  String toolName() {
    return toolName;
  }

  @Nullable
  String toolDescription() {
    return toolDescription;
  }

  @Nullable
  String toolInput() {
    return toolInput;
  }

  @Nullable
  private static String nonEmpty(@Nullable String value) {
    return value == null || value.isEmpty() ? null : value;
  }
}
