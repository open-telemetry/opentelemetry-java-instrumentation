/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.incubating.EventIncubatingAttributes.EVENT_NAME;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_PROVIDER_NAME;
import static java.util.Collections.emptyMap;
import static java.util.Collections.singletonList;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.openai.core.JsonField;
import com.openai.core.ObjectMappers;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionAssistantMessageParam;
import com.openai.models.chat.completions.ChatCompletionCreateParams;
import com.openai.models.chat.completions.ChatCompletionDeveloperMessageParam;
import com.openai.models.chat.completions.ChatCompletionMessageParam;
import com.openai.models.chat.completions.ChatCompletionSystemMessageParam;
import com.openai.models.chat.completions.ChatCompletionToolMessageParam;
import com.openai.models.chat.completions.ChatCompletionUserMessageParam;
import io.opentelemetry.api.common.KeyValue;
import io.opentelemetry.api.common.Value;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.logs.SdkLoggerProvider;
import io.opentelemetry.sdk.logs.export.SimpleLogRecordProcessor;
import io.opentelemetry.sdk.testing.exporter.InMemoryLogRecordExporter;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@SuppressWarnings("deprecation") // using deprecated semconv
class ChatCompletionEventsHelperTest {

  @ParameterizedTest
  @MethodSource("messages")
  void exportsPromptBody(
      ChatCompletionMessageParam message,
      boolean captureMessageContent,
      String eventName,
      Value<?> expectedBody) {
    InMemoryLogRecordExporter exporter = InMemoryLogRecordExporter.create();
    try (SdkLoggerProvider loggerProvider =
        SdkLoggerProvider.builder()
            .addLogRecordProcessor(SimpleLogRecordProcessor.create(exporter))
            .build()) {
      ChatCompletionEventsHelper.emitPromptLogEvents(
          Context.root(),
          loggerProvider.get("test"),
          ChatCompletionCreateParams.builder().model("test").addMessage(message).build(),
          captureMessageContent);

      assertThat(exporter.getFinishedLogRecordItems())
          .singleElement()
          .satisfies(log ->
              assertThat(log)
                  .hasAttributesSatisfyingExactly(
                      equalTo(EVENT_NAME, eventName), equalTo(GEN_AI_PROVIDER_NAME, "openai"))
                  .hasBody(expectedBody));
    }
  }

  private static Stream<Arguments> messages() {
    return Stream.of(
        argumentSet(
            "assistant content excluded",
            ChatCompletionMessageParam.ofAssistant(
                ChatCompletionAssistantMessageParam.builder().content("hello").build()),
            false,
            "gen_ai.assistant.message",
            null),
        argumentSet(
            "assistant without content",
            ChatCompletionMessageParam.ofAssistant(
                ChatCompletionAssistantMessageParam.builder().build()),
            true,
            "gen_ai.assistant.message",
            null),
        argumentSet(
            "system without content",
            ChatCompletionMessageParam.ofSystem(
                ChatCompletionSystemMessageParam.builder()
                    .content(JsonField.ofNullable(null))
                    .build()),
            true,
            "gen_ai.system.message",
            null),
        argumentSet(
            "developer without content",
            ChatCompletionMessageParam.ofDeveloper(
                ChatCompletionDeveloperMessageParam.builder()
                    .content(JsonField.ofNullable(null))
                    .build()),
            true,
            "gen_ai.system.message",
            Value.of(KeyValue.of("role", Value.of("developer")))),
        argumentSet(
            "user without content",
            ChatCompletionMessageParam.ofUser(
                ChatCompletionUserMessageParam.builder()
                    .content(JsonField.ofNullable(null))
                    .build()),
            true,
            "gen_ai.user.message",
            null),
        argumentSet(
            "tool without content or id",
            ChatCompletionMessageParam.ofTool(
                ChatCompletionToolMessageParam.builder()
                    .content(JsonField.ofNullable(null))
                    .toolCallId(JsonField.ofNullable(null))
                    .build()),
            true,
            "gen_ai.tool.message",
            null),
        argumentSet(
            "non-default role retained",
            ChatCompletionMessageParam.ofDeveloper(
                ChatCompletionDeveloperMessageParam.builder().content("hello").build()),
            false,
            "gen_ai.system.message",
            Value.of(KeyValue.of("role", Value.of("developer")))),
        argumentSet(
            "captured empty content",
            ChatCompletionMessageParam.ofUser(
                ChatCompletionUserMessageParam.builder().content("").build()),
            true,
            "gen_ai.user.message",
            Value.of(KeyValue.of("content", Value.of("")))));
  }

  @ParameterizedTest
  @MethodSource("functionToolCalls")
  void exportsFunctionToolCalls(String toolCall, boolean captureMessageContent, Value<?> expected)
      throws JsonProcessingException {
    ChatCompletion completion =
        ObjectMappers.jsonMapper()
            .readValue(
                "{\"choices\":[{\"index\":0,\"finish_reason\":\"tool_calls\","
                    + "\"message\":{\"role\":\"assistant\",\"tool_calls\":["
                    + toolCall
                    + "]}}]}",
                ChatCompletion.class);
    ChatCompletionMessageParam message =
        ChatCompletionMessageParam.ofAssistant(
            ChatCompletionAssistantMessageParam.builder()
                .toolCalls(
                    completion
                        ._choices()
                        .asKnown()
                        .orElseThrow(AssertionError::new)
                        .get(0)
                        ._message()
                        .asKnown()
                        .orElseThrow(AssertionError::new)
                        ._toolCalls()
                        .asKnown()
                        .orElseThrow(AssertionError::new))
                .build());
    InMemoryLogRecordExporter exporter = InMemoryLogRecordExporter.create();
    try (SdkLoggerProvider loggerProvider =
        SdkLoggerProvider.builder()
            .addLogRecordProcessor(SimpleLogRecordProcessor.create(exporter))
            .build()) {
      ChatCompletionEventsHelper.emitPromptLogEvents(
          Context.root(),
          loggerProvider.get("test"),
          ChatCompletionCreateParams.builder().model("test").addMessage(message).build(),
          captureMessageContent);
      ChatCompletionEventsHelper.emitCompletionLogEvents(
          Context.root(), loggerProvider.get("test"), completion, captureMessageContent);

      Value<?> toolCalls = Value.of(singletonList(expected));
      Map<String, Value<?>> completionBody = new HashMap<>();
      completionBody.put("index", Value.of(0L));
      completionBody.put("finish_reason", Value.of("tool_calls"));
      completionBody.put("message", Value.of(KeyValue.of("tool_calls", toolCalls)));
      assertThat(exporter.getFinishedLogRecordItems())
          .satisfiesExactly(
              log -> assertThat(log).hasBody(Value.of(KeyValue.of("tool_calls", toolCalls))),
              log -> assertThat(log).hasBody(Value.of(completionBody)));
    }
  }

  private static Stream<Arguments> functionToolCalls() {
    return Stream.of(
        argumentSet(
            "valid with content",
            "{\"type\":\"function\",\"id\":\"call\",\"function\":{\"name\":\"weather\","
                + "\"arguments\":\"secret\"}}",
            true,
            toolCall("call", "weather", Value.of("secret"))),
        argumentSet(
            "valid without content",
            "{\"type\":\"function\",\"id\":\"call\",\"function\":{\"name\":\"weather\","
                + "\"arguments\":\"secret\"}}",
            false,
            toolCall("call", "weather", null)),
        argumentSet(
            "missing id and arguments",
            "{\"type\":\"function\",\"function\":{\"name\":\"weather\"}}",
            true,
            toolCall(null, "weather", null)),
        argumentSet(
            "missing name",
            "{\"type\":\"function\",\"id\":\"call\",\"function\":{\"arguments\":\"secret\"}}",
            true,
            toolCall("call", null, Value.of("secret"))),
        argumentSet(
            "malformed id and name",
            "{\"type\":\"function\",\"id\":42,\"function\":{\"name\":42,"
                + "\"arguments\":\"secret\"}}",
            true,
            toolCall(null, null, Value.of("secret"))),
        argumentSet(
            "malformed arguments",
            "{\"type\":\"function\",\"id\":\"call\",\"function\":{\"name\":\"weather\","
                + "\"arguments\":42}}",
            true,
            toolCall("call", "weather", null)),
        argumentSet(
            "null fields",
            "{\"type\":\"function\",\"id\":null,\"function\":{\"name\":null,\"arguments\":null}}",
            true,
            toolCall(null, null, null)),
        argumentSet(
            "empty strings retained",
            "{\"type\":\"function\",\"id\":\"\",\"function\":{\"name\":\"\",\"arguments\":\"\"}}",
            true,
            toolCall("", "", Value.of(""))),
        argumentSet(
            "empty arguments excluded without content",
            "{\"type\":\"function\",\"id\":\"\",\"function\":{\"name\":\"\",\"arguments\":\"\"}}",
            false,
            toolCall("", "", null)),
        argumentSet(
            "missing function",
            "{\"type\":\"function\",\"id\":\"call\"}",
            true,
            Value.of(emptyMap())),
        argumentSet(
            "malformed function",
            "{\"type\":\"function\",\"id\":\"call\",\"function\":42}",
            true,
            Value.of(emptyMap())));
  }

  private static Value<?> toolCall(String id, String name, Value<?> arguments) {
    Map<String, Value<?>> function = new HashMap<>();
    if (name != null) {
      function.put("name", Value.of(name));
    }
    if (arguments != null) {
      function.put("arguments", arguments);
    }
    Map<String, Value<?>> result = new HashMap<>();
    if (id != null) {
      result.put("id", Value.of(id));
    }
    result.put("type", Value.of("function"));
    result.put("function", Value.of(function));
    return Value.of(result);
  }
}
