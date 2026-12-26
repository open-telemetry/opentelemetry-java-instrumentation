/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0;

import io.opentelemetry.api.common.KeyValue;
import io.opentelemetry.api.common.Value;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiToolAttributesGetter;
import javax.annotation.Nullable;

class SpringAiToolAttributesGetter
    implements GenAiToolAttributesGetter<SpringAiToolRequest, String> {

  @Nullable
  @Override
  public String getToolName(SpringAiToolRequest request) {
    return request.toolName();
  }

  @Nullable
  @Override
  public String getToolDescription(SpringAiToolRequest request) {
    return request.toolDescription();
  }

  @Override
  public String getToolType(SpringAiToolRequest request) {
    return "function";
  }

  @Nullable
  @Override
  public Value<?> getToolCallArguments(SpringAiToolRequest request) {
    return SpringAiJsonValueParser.parseObject(request.toolInput());
  }

  @Nullable
  @Override
  public Value<?> getToolCallResult(SpringAiToolRequest request, @Nullable String response) {
    Value<?> parsed = SpringAiJsonValueParser.parseValueOrString(response);
    return parsed == null ? null : Value.of(KeyValue.of("value", parsed));
  }
}
