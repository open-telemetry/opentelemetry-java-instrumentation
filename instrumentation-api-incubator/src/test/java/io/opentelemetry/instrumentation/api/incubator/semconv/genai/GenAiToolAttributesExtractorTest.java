/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.genai;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.api.common.AttributeKey.valueKey;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.api.common.KeyValue;
import io.opentelemetry.api.common.Value;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import javax.annotation.Nullable;
import org.junit.jupiter.api.Test;

class GenAiToolAttributesExtractorTest {

  private static final AttributeKey<String> GEN_AI_OPERATION_NAME =
      stringKey("gen_ai.operation.name");
  private static final AttributeKey<String> GEN_AI_AGENT_NAME = stringKey("gen_ai.agent.name");
  private static final AttributeKey<String> GEN_AI_CONVERSATION_ID =
      stringKey("gen_ai.conversation.id");
  private static final AttributeKey<String> GEN_AI_TOOL_CALL_ID = stringKey("gen_ai.tool.call.id");
  private static final AttributeKey<String> GEN_AI_TOOL_DESCRIPTION =
      stringKey("gen_ai.tool.description");
  private static final AttributeKey<String> GEN_AI_TOOL_NAME = stringKey("gen_ai.tool.name");
  private static final AttributeKey<String> GEN_AI_TOOL_TYPE = stringKey("gen_ai.tool.type");
  private static final AttributeKey<Value<?>> GEN_AI_TOOL_CALL_ARGUMENTS =
      valueKey("gen_ai.tool.call.arguments");
  private static final AttributeKey<Value<?>> GEN_AI_TOOL_CALL_RESULT =
      valueKey("gen_ai.tool.call.result");

  @Test
  void shouldExtractToolAttributesWithoutContentByDefault() {
    Value<?> arguments = Value.of(KeyValue.of("location", Value.of("Paris")));
    Value<?> result = Value.of(KeyValue.of("value", Value.of("rainy, 57F")));
    ToolRequest request =
        new ToolRequest(
            "weather-agent",
            "conv_123",
            "get_weather",
            "Look up the current weather",
            "function",
            arguments);
    ToolResponse response = new ToolResponse("call_abc123", result);

    AttributesExtractor<ToolRequest, ToolResponse> extractor =
        GenAiToolAttributesExtractor.create(new TestToolGetter());

    AttributesBuilder startBuilder = Attributes.builder();
    extractor.onStart(startBuilder, Context.root(), request);
    AttributesBuilder endBuilder = Attributes.builder();
    extractor.onEnd(endBuilder, Context.root(), request, response, null);

    assertThat(startBuilder.build())
        .isEqualTo(
            Attributes.builder()
                .put(GEN_AI_OPERATION_NAME, "execute_tool")
                .put(GEN_AI_AGENT_NAME, "weather-agent")
                .put(GEN_AI_CONVERSATION_ID, "conv_123")
                .put(GEN_AI_TOOL_NAME, "get_weather")
                .put(GEN_AI_TOOL_DESCRIPTION, "Look up the current weather")
                .put(GEN_AI_TOOL_TYPE, "function")
                .build());
    assertThat(endBuilder.build())
        .isEqualTo(Attributes.builder().put(GEN_AI_TOOL_CALL_ID, "call_abc123").build());
  }

  @Test
  void shouldExtractToolCallArgumentsAndResultWhenCaptureMessageContentEnabled() {
    Value<?> arguments = Value.of(KeyValue.of("location", Value.of("Paris")));
    Value<?> result = Value.of(KeyValue.of("value", Value.of("rainy, 57F")));
    ToolRequest request =
        new ToolRequest(
            null, null, "get_weather", "Look up the current weather", "function", arguments);
    ToolResponse response = new ToolResponse("call_abc123", result);

    AttributesExtractor<ToolRequest, ToolResponse> extractor =
        GenAiToolAttributesExtractor.builder(new TestToolGetter())
            .setCaptureMessageContent(true)
            .build();

    AttributesBuilder startBuilder = Attributes.builder();
    extractor.onStart(startBuilder, Context.root(), request);
    AttributesBuilder endBuilder = Attributes.builder();
    extractor.onEnd(endBuilder, Context.root(), request, response, null);

    assertThat(startBuilder.build())
        .isEqualTo(
            Attributes.builder()
                .put(GEN_AI_OPERATION_NAME, "execute_tool")
                .put(GEN_AI_TOOL_NAME, "get_weather")
                .put(GEN_AI_TOOL_DESCRIPTION, "Look up the current weather")
                .put(GEN_AI_TOOL_TYPE, "function")
                .put(GEN_AI_TOOL_CALL_ARGUMENTS, arguments)
                .build());
    assertThat(endBuilder.build())
        .isEqualTo(
            Attributes.builder()
                .put(GEN_AI_TOOL_CALL_ID, "call_abc123")
                .put(GEN_AI_TOOL_CALL_RESULT, result)
                .build());
  }

  @Test
  void shouldRecordErrorTypeAndOmitNullAttributes() {
    ToolRequest request = new ToolRequest(null, null, null, null, null, null);

    AttributesExtractor<ToolRequest, ToolResponse> extractor =
        GenAiToolAttributesExtractor.create(new TestToolGetter());

    AttributesBuilder startBuilder = Attributes.builder();
    extractor.onStart(startBuilder, Context.root(), request);
    AttributesBuilder endBuilder = Attributes.builder();
    extractor.onEnd(
        endBuilder, Context.root(), request, null, new IllegalStateException("tool failed"));

    assertThat(startBuilder.build())
        .isEqualTo(Attributes.builder().put(GEN_AI_OPERATION_NAME, "execute_tool").build());
    assertThat(endBuilder.build())
        .isEqualTo(
            Attributes.builder().put(ERROR_TYPE, IllegalStateException.class.getName()).build());
  }

  static class ToolRequest {
    @Nullable final String agentName;
    @Nullable final String conversationId;
    @Nullable final String name;
    @Nullable final String description;
    @Nullable final String type;
    @Nullable final Value<?> arguments;

    ToolRequest(
        @Nullable String agentName,
        @Nullable String conversationId,
        @Nullable String name,
        @Nullable String description,
        @Nullable String type,
        @Nullable Value<?> arguments) {
      this.agentName = agentName;
      this.conversationId = conversationId;
      this.name = name;
      this.description = description;
      this.type = type;
      this.arguments = arguments;
    }
  }

  static class ToolResponse {
    @Nullable final String callId;
    @Nullable final Value<?> result;

    ToolResponse(@Nullable String callId, @Nullable Value<?> result) {
      this.callId = callId;
      this.result = result;
    }
  }

  static class TestToolGetter implements GenAiToolAttributesGetter<ToolRequest, ToolResponse> {
    @Nullable
    @Override
    public String getAgentName(ToolRequest request) {
      return request.agentName;
    }

    @Nullable
    @Override
    public String getConversationId(ToolRequest request) {
      return request.conversationId;
    }

    @Nullable
    @Override
    public String getToolName(ToolRequest request) {
      return request.name;
    }

    @Nullable
    @Override
    public String getToolDescription(ToolRequest request) {
      return request.description;
    }

    @Nullable
    @Override
    public String getToolType(ToolRequest request) {
      return request.type;
    }

    @Nullable
    @Override
    public String getToolCallId(ToolRequest request, @Nullable ToolResponse response) {
      return response == null ? null : response.callId;
    }

    @Nullable
    @Override
    public Value<?> getToolCallArguments(ToolRequest request) {
      return request.arguments;
    }

    @Nullable
    @Override
    public Value<?> getToolCallResult(ToolRequest request, @Nullable ToolResponse response) {
      return response == null ? null : response.result;
    }
  }
}
