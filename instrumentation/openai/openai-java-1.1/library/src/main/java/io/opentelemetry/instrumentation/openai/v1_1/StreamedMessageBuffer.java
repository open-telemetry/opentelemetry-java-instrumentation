/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import static java.util.stream.Collectors.toList;

import com.openai.core.JsonField;
import com.openai.core.JsonValue;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionChunk;
import io.opentelemetry.api.common.Value;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.annotation.Nullable;

final class StreamedMessageBuffer {
  private final long index;
  private final boolean captureMessageContent;

  @Nullable String finishReason;

  @Nullable private StringBuilder message;
  @Nullable private Map<Long, ToolCallBuffer> toolCalls;

  StreamedMessageBuffer(long index, boolean captureMessageContent) {
    this.index = index;
    this.captureMessageContent = captureMessageContent;
  }

  ChatCompletion.Choice toChoice() {
    ChatCompletion.Choice.Builder choice =
        ChatCompletion.Choice.builder()
            .index(index)
            .logprobs(Optional.empty())
            .message(JsonField.ofNullable(null));
    if (finishReason != null) {
      choice.finishReason(ChatCompletion.Choice.FinishReason.of(finishReason));
    } else {
      // The caller may close the stream before the finish reason arrives.
      choice.finishReason(JsonField.ofNullable(null));
    }
    return choice.build();
  }

  Value<?> toEventBody() {
    Map<String, Value<?>> body = new HashMap<>();
    if (message != null) {
      body.put("content", Value.of(message.toString()));
    }
    if (toolCalls != null) {
      List<Value<?>> toolCallsJson =
          toolCalls.values().stream()
              .map(StreamedMessageBuffer::buildToolCallEventObject)
              .collect(toList());
      body.put("tool_calls", Value.of(toolCallsJson));
    }
    return Value.of(body);
  }

  void append(ChatCompletionChunk.Choice.Delta delta) {
    if (captureMessageContent) {
      String content = delta._content().asKnown().orElse(null);
      if (content != null) {
        if (message == null) {
          message = new StringBuilder();
        }
        message.append(content);
      }
    }

    List<ChatCompletionChunk.Choice.Delta.ToolCall> calls =
        delta._toolCalls().asKnown().orElse(null);
    if (calls != null) {
      if (toolCalls == null) {
        toolCalls = new HashMap<>();
      }

      for (ChatCompletionChunk.Choice.Delta.ToolCall toolCall : calls) {
        Long index = toolCall._index().asKnown().orElse(null);
        if (index == null) {
          continue;
        }
        ToolCallBuffer buffer = toolCalls.computeIfAbsent(index, unused -> new ToolCallBuffer());
        toolCall._id().asKnown().ifPresent(id -> buffer.id = id);
        // The SDK uses a typed wrapper through 4.x and raw JSON starting in 5.0.
        JsonField<?> type = toolCall._type();
        String typeValue = type.asString().orElse(null);
        if (typeValue == null) {
          Object knownType = type.asKnown().orElse(null);
          if (knownType instanceof JsonField<?>) {
            typeValue = ((JsonField<?>) knownType).asString().orElse(null);
          } else if (knownType != null) {
            JsonField<?> rawType = JsonValue.from(knownType);
            typeValue = rawType.asString().orElse(null);
          }
        }
        if (typeValue != null) {
          buffer.type = typeValue;
        }
        toolCall
            ._function()
            .asKnown()
            .ifPresent(function -> {
              function._name().asKnown().ifPresent(name -> buffer.function.name = name);
              if (captureMessageContent) {
                function
                    ._arguments()
                    .asKnown()
                    .ifPresent(args -> {
                      if (buffer.function.arguments == null) {
                        buffer.function.arguments = new StringBuilder();
                      }
                      buffer.function.arguments.append(args);
                    });
              }
            });
      }
    }
  }

  private static Value<?> buildToolCallEventObject(ToolCallBuffer call) {
    Map<String, Value<?>> result = new HashMap<>();
    if (call.id != null) {
      result.put("id", Value.of(call.id));
    }
    if (call.type != null) {
      result.put("type", Value.of(call.type));
    }

    Map<String, Value<?>> function = new HashMap<>();
    if (call.function.name != null) {
      function.put("name", Value.of(call.function.name));
    }
    if (call.function.arguments != null) {
      function.put("arguments", Value.of(call.function.arguments.toString()));
    }
    result.put("function", Value.of(function));

    return Value.of(result);
  }

  private static class FunctionBuffer {
    @Nullable String name;
    @Nullable StringBuilder arguments;
  }

  private static class ToolCallBuffer {
    @Nullable String id;
    final FunctionBuffer function = new FunctionBuffer();
    @Nullable String type;
  }
}
