/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0;

import static io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0.SpringAiSingletons.captureMessageContent;
import static io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0.SpringAiSingletons.eventLogger;
import static io.opentelemetry.semconv.incubating.EventIncubatingAttributes.EVENT_NAME;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_PROVIDER_NAME;
import static java.util.Collections.emptyList;

import io.opentelemetry.api.common.Value;
import io.opentelemetry.context.Context;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

class SpringAiMessageEvents {
  public static void emitPromptEvents(Context context, SpringAiRequest request) {
    boolean captureContent = captureMessageContent();
    for (Message message : request.prompt().getInstructions()) {
      if (message instanceof ToolResponseMessage toolResponseMessage) {
        emitToolResponseEvents(context, request, toolResponseMessage, captureContent);
        continue;
      }
      String eventName = eventName(message.getMessageType());
      if (eventName != null) {
        emitEvent(context, request, eventName, promptMessageBody(message, captureContent));
      }
    }
  }

  public static void emitResponseEvents(
      Context context,
      SpringAiRequest request,
      @Nullable ChatResponse response,
      @Nullable List<String> streamedContents) {
    if (response == null) {
      return;
    }

    boolean captureContent = captureMessageContent();
    List<Generation> results = response.getResults();
    for (int position = 0; position < results.size(); position++) {
      emitEvent(
          context,
          request,
          "gen_ai.choice",
          choiceBody(results.get(position), position, streamedContents, captureContent));
    }
  }

  private static void emitToolResponseEvents(
      Context context,
      SpringAiRequest request,
      ToolResponseMessage toolResponseMessage,
      boolean captureContent) {
    List<ToolResponseMessage.ToolResponse> responses = toolResponseMessage.getResponses();
    if (responses == null || responses.isEmpty()) {
      return;
    }
    for (ToolResponseMessage.ToolResponse response : responses) {
      Value<?> body = toolResponseBody(response, captureContent);
      if (body != null) {
        emitEvent(context, request, "gen_ai.tool.message", body);
      }
    }
  }

  @SuppressWarnings("deprecation") // using deprecated semconv
  private static void emitEvent(
      Context context, SpringAiRequest request, String eventName, Value<?> body) {
    eventLogger()
        .logRecordBuilder()
        .setAttribute(EVENT_NAME, eventName)
        .setAttribute(GEN_AI_PROVIDER_NAME, request.provider())
        .setContext(context)
        .setBody(body)
        .emit();
  }

  @Nullable
  private static String eventName(MessageType messageType) {
    if (messageType == MessageType.SYSTEM) {
      return "gen_ai.system.message";
    }
    if (messageType == MessageType.USER) {
      return "gen_ai.user.message";
    }
    if (messageType == MessageType.ASSISTANT) {
      return "gen_ai.assistant.message";
    }
    if (messageType == MessageType.TOOL) {
      return "gen_ai.tool.message";
    }
    return null;
  }

  private static Value<?> promptMessageBody(Message message, boolean captureContent) {
    Map<String, Value<?>> body = new LinkedHashMap<>();
    List<AssistantMessage.ToolCall> toolCalls = toolCalls(message);
    if (captureContent) {
      String content = message.getText();
      if (content != null && (!content.isEmpty() || toolCalls.isEmpty())) {
        body.put("content", Value.of(content));
      }
    }
    addToolCalls(body, toolCalls, captureContent);
    return Value.of(body);
  }

  private static Value<?> choiceBody(
      Generation generation,
      int position,
      @Nullable List<String> streamedContents,
      boolean captureContent) {
    Map<String, Value<?>> body = new LinkedHashMap<>();
    String finishReason = finishReason(generation);
    if (finishReason != null && !finishReason.isEmpty()) {
      body.put("finish_reason", Value.of(finishReason));
    }
    body.put("index", Value.of(choiceIndex(generation, position)));

    AssistantMessage output = generation.getOutput();
    Map<String, Value<?>> message = new LinkedHashMap<>();
    if (captureContent) {
      String content =
          streamedContents != null && position < streamedContents.size()
              ? streamedContents.get(position)
              : output.getText();
      putString(message, "content", content);
    }
    addToolCalls(message, toolCalls(output), captureContent);
    body.put("message", Value.of(message));
    return Value.of(body);
  }

  @Nullable
  private static Value<?> toolResponseBody(
      ToolResponseMessage.ToolResponse response, boolean captureContent) {
    String id = response.id();
    if (id == null) {
      return null;
    }
    Map<String, Value<?>> body = new LinkedHashMap<>();
    body.put("id", Value.of(id));
    putString(body, "name", response.name());
    if (captureContent) {
      putString(body, "content", response.responseData());
    }
    return Value.of(body);
  }

  @Nullable
  private static String finishReason(Generation generation) {
    ChatGenerationMetadata metadata = generation.getMetadata();
    return metadata == null ? null : metadata.getFinishReason();
  }

  private static List<AssistantMessage.ToolCall> toolCalls(Message message) {
    if (message instanceof AssistantMessage assistantMessage) {
      List<AssistantMessage.ToolCall> toolCalls = assistantMessage.getToolCalls();
      return toolCalls == null ? emptyList() : toolCalls;
    }
    return emptyList();
  }

  private static void addToolCalls(
      Map<String, Value<?>> body,
      List<AssistantMessage.ToolCall> toolCalls,
      boolean captureContent) {
    if (toolCalls.isEmpty()) {
      return;
    }
    List<Value<?>> values = new ArrayList<>(toolCalls.size());
    for (AssistantMessage.ToolCall toolCall : toolCalls) {
      values.add(toolCallValue(toolCall, captureContent));
    }
    body.put("tool_calls", Value.of(values));
  }

  private static Value<?> toolCallValue(
      AssistantMessage.ToolCall toolCall, boolean captureContent) {
    Map<String, Value<?>> result = new LinkedHashMap<>();
    Map<String, Value<?>> function = new LinkedHashMap<>();
    putString(function, "name", toolCall.name());
    if (captureContent) {
      putString(function, "arguments", toolCall.arguments());
    }
    result.put("function", Value.of(function));
    putString(result, "id", toolCall.id());
    putString(result, "type", toolCall.type());
    return Value.of(result);
  }

  static int choiceIndex(Generation generation, int fallback) {
    Map<String, Object> metadata = generation.getOutput().getMetadata();
    if (metadata == null) {
      return fallback;
    }
    Object value = metadata.get("index");
    if (!(value instanceof Number number)) {
      return fallback;
    }
    long index = number.longValue();
    return index >= 0 && index <= Integer.MAX_VALUE ? (int) index : fallback;
  }

  private static void putString(Map<String, Value<?>> values, String key, @Nullable String value) {
    if (value != null) {
      values.put(key, Value.of(value));
    }
  }

  private SpringAiMessageEvents() {}
}
