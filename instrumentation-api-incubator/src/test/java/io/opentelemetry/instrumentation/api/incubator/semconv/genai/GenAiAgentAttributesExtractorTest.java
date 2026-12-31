/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.genai;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.api.common.AttributeKey.valueKey;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static java.util.Collections.singletonList;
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

class GenAiAgentAttributesExtractorTest {

  private static final AttributeKey<String> GEN_AI_OPERATION_NAME =
      stringKey("gen_ai.operation.name");
  private static final AttributeKey<String> GEN_AI_PROVIDER_NAME =
      stringKey("gen_ai.provider.name");
  private static final AttributeKey<String> GEN_AI_AGENT_ID = stringKey("gen_ai.agent.id");
  private static final AttributeKey<String> GEN_AI_AGENT_NAME = stringKey("gen_ai.agent.name");
  private static final AttributeKey<String> GEN_AI_AGENT_DESCRIPTION =
      stringKey("gen_ai.agent.description");
  private static final AttributeKey<String> GEN_AI_AGENT_VERSION =
      stringKey("gen_ai.agent.version");
  private static final AttributeKey<String> GEN_AI_CONVERSATION_ID =
      stringKey("gen_ai.conversation.id");
  private static final AttributeKey<String> GEN_AI_DATA_SOURCE_ID =
      stringKey("gen_ai.data_source.id");
  private static final AttributeKey<String> GEN_AI_REQUEST_MODEL =
      stringKey("gen_ai.request.model");
  private static final AttributeKey<Value<?>> GEN_AI_INPUT_MESSAGES =
      valueKey("gen_ai.input.messages");
  private static final AttributeKey<Value<?>> GEN_AI_OUTPUT_MESSAGES =
      valueKey("gen_ai.output.messages");
  private static final AttributeKey<Value<?>> GEN_AI_SYSTEM_INSTRUCTIONS =
      valueKey("gen_ai.system_instructions");

  @Test
  void shouldExtractAgentAttributesWithoutContentByDefault() {
    Value<?> input = Value.of(singletonList(Value.of(KeyValue.of("role", Value.of("user")))));
    Value<?> output = Value.of(singletonList(Value.of(KeyValue.of("role", Value.of("assistant")))));
    Value<?> system = Value.of(singletonList(Value.of(KeyValue.of("type", Value.of("text")))));
    AgentRequest request =
        new AgentRequest(
            "aws.bedrock",
            "agent-123",
            "Math Tutor",
            "Helps with math problems",
            "v1",
            "conv-456",
            "kb-789",
            "claude-3-5-sonnet",
            input,
            system);
    AgentResponse response = new AgentResponse(output);

    AttributesExtractor<AgentRequest, AgentResponse> extractor =
        GenAiAgentAttributesExtractor.create(new TestAgentGetter());

    AttributesBuilder startBuilder = Attributes.builder();
    extractor.onStart(startBuilder, Context.root(), request);
    AttributesBuilder endBuilder = Attributes.builder();
    extractor.onEnd(endBuilder, Context.root(), request, response, null);

    assertThat(startBuilder.build())
        .isEqualTo(
            Attributes.builder()
                .put(GEN_AI_OPERATION_NAME, "invoke_agent")
                .put(GEN_AI_PROVIDER_NAME, "aws.bedrock")
                .put(GEN_AI_AGENT_ID, "agent-123")
                .put(GEN_AI_AGENT_NAME, "Math Tutor")
                .put(GEN_AI_AGENT_DESCRIPTION, "Helps with math problems")
                .put(GEN_AI_AGENT_VERSION, "v1")
                .put(GEN_AI_CONVERSATION_ID, "conv-456")
                .put(GEN_AI_DATA_SOURCE_ID, "kb-789")
                .put(GEN_AI_REQUEST_MODEL, "claude-3-5-sonnet")
                .build());
    assertThat(endBuilder.build()).isEqualTo(Attributes.empty());
  }

  @Test
  void shouldExtractContentAttributesWhenCaptureMessageContentEnabled() {
    Value<?> input = Value.of(singletonList(Value.of(KeyValue.of("role", Value.of("user")))));
    Value<?> output = Value.of(singletonList(Value.of(KeyValue.of("role", Value.of("assistant")))));
    Value<?> system = Value.of(singletonList(Value.of(KeyValue.of("type", Value.of("text")))));
    AgentRequest request =
        new AgentRequest(
            "aws.bedrock", "agent-123", null, null, "alias-1", "sess-1", null, null, input, system);
    AgentResponse response = new AgentResponse(output);

    AttributesExtractor<AgentRequest, AgentResponse> extractor =
        GenAiAgentAttributesExtractor.builder(new TestAgentGetter())
            .setCaptureMessageContent(true)
            .build();

    AttributesBuilder startBuilder = Attributes.builder();
    extractor.onStart(startBuilder, Context.root(), request);
    AttributesBuilder endBuilder = Attributes.builder();
    extractor.onEnd(endBuilder, Context.root(), request, response, null);

    assertThat(startBuilder.build())
        .isEqualTo(
            Attributes.builder()
                .put(GEN_AI_OPERATION_NAME, "invoke_agent")
                .put(GEN_AI_PROVIDER_NAME, "aws.bedrock")
                .put(GEN_AI_AGENT_ID, "agent-123")
                .put(GEN_AI_AGENT_VERSION, "alias-1")
                .put(GEN_AI_CONVERSATION_ID, "sess-1")
                .put(GEN_AI_INPUT_MESSAGES, input)
                .put(GEN_AI_SYSTEM_INSTRUCTIONS, system)
                .build());
    assertThat(endBuilder.build())
        .isEqualTo(Attributes.builder().put(GEN_AI_OUTPUT_MESSAGES, output).build());
  }

  @Test
  void shouldRecordErrorTypeAndOmitNullAttributes() {
    AgentRequest request =
        new AgentRequest(null, null, null, null, null, null, null, null, null, null);

    AttributesExtractor<AgentRequest, AgentResponse> extractor =
        GenAiAgentAttributesExtractor.create(new TestAgentGetter());

    AttributesBuilder startBuilder = Attributes.builder();
    extractor.onStart(startBuilder, Context.root(), request);
    AttributesBuilder endBuilder = Attributes.builder();
    extractor.onEnd(
        endBuilder, Context.root(), request, null, new IllegalStateException("agent failed"));

    assertThat(startBuilder.build())
        .isEqualTo(Attributes.builder().put(GEN_AI_OPERATION_NAME, "invoke_agent").build());
    assertThat(endBuilder.build())
        .isEqualTo(
            Attributes.builder().put(ERROR_TYPE, IllegalStateException.class.getName()).build());
  }

  static class AgentRequest {
    @Nullable final String providerName;
    @Nullable final String id;
    @Nullable final String name;
    @Nullable final String description;
    @Nullable final String version;
    @Nullable final String conversationId;
    @Nullable final String dataSourceId;
    @Nullable final String requestModel;
    @Nullable final Value<?> inputMessages;
    @Nullable final Value<?> systemInstructions;

    AgentRequest(
        @Nullable String providerName,
        @Nullable String id,
        @Nullable String name,
        @Nullable String description,
        @Nullable String version,
        @Nullable String conversationId,
        @Nullable String dataSourceId,
        @Nullable String requestModel,
        @Nullable Value<?> inputMessages,
        @Nullable Value<?> systemInstructions) {
      this.providerName = providerName;
      this.id = id;
      this.name = name;
      this.description = description;
      this.version = version;
      this.conversationId = conversationId;
      this.dataSourceId = dataSourceId;
      this.requestModel = requestModel;
      this.inputMessages = inputMessages;
      this.systemInstructions = systemInstructions;
    }
  }

  static class AgentResponse {
    @Nullable final Value<?> outputMessages;

    AgentResponse(@Nullable Value<?> outputMessages) {
      this.outputMessages = outputMessages;
    }
  }

  static class TestAgentGetter implements GenAiAgentAttributesGetter<AgentRequest, AgentResponse> {
    @Nullable
    @Override
    public String getProviderName(AgentRequest request) {
      return request.providerName;
    }

    @Nullable
    @Override
    public String getAgentId(AgentRequest request) {
      return request.id;
    }

    @Nullable
    @Override
    public String getAgentName(AgentRequest request) {
      return request.name;
    }

    @Nullable
    @Override
    public String getAgentDescription(AgentRequest request) {
      return request.description;
    }

    @Nullable
    @Override
    public String getAgentVersion(AgentRequest request) {
      return request.version;
    }

    @Nullable
    @Override
    public String getConversationId(AgentRequest request) {
      return request.conversationId;
    }

    @Nullable
    @Override
    public String getDataSourceId(AgentRequest request) {
      return request.dataSourceId;
    }

    @Nullable
    @Override
    public String getRequestModel(AgentRequest request) {
      return request.requestModel;
    }

    @Nullable
    @Override
    public Value<?> getInputMessages(AgentRequest request) {
      return request.inputMessages;
    }

    @Nullable
    @Override
    public Value<?> getOutputMessages(AgentRequest request, @Nullable AgentResponse response) {
      return response == null ? null : response.outputMessages;
    }

    @Nullable
    @Override
    public Value<?> getSystemInstructions(AgentRequest request) {
      return request.systemInstructions;
    }
  }
}
