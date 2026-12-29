/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v2_2.internal;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.stream.Collectors.toList;

import io.opentelemetry.api.common.Value;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import software.amazon.awssdk.core.document.Document;
import software.amazon.awssdk.protocols.json.SdkJsonGenerator;
import software.amazon.awssdk.services.bedrockruntime.model.ContentBlock;
import software.amazon.awssdk.services.bedrockruntime.model.Message;
import software.amazon.awssdk.services.bedrockruntime.model.ToolResultBlock;
import software.amazon.awssdk.services.bedrockruntime.model.ToolResultContentBlock;
import software.amazon.awssdk.services.bedrockruntime.model.ToolUseBlock;
import software.amazon.awssdk.thirdparty.jackson.core.JsonFactory;

final class BedrockMessageConverter {
  private static final JsonFactory jsonFactory = new JsonFactory();

  @Nullable
  static Value<?> convertMessage(
      Message message, int index, @Nullable String stopReason, boolean captureMessageContent) {
    StringBuilder text = null;
    List<ToolUseBlock> toolCalls = null;
    for (ContentBlock content : message.content()) {
      if (captureMessageContent && content.text() != null) {
        if (text == null) {
          text = new StringBuilder();
        }
        text.append(content.text());
      }
      if (content.toolUse() != null) {
        if (toolCalls == null) {
          toolCalls = new ArrayList<>();
        }
        toolCalls.add(content.toolUse());
      }
    }

    return convertMessageData(text, toolCalls, index, stopReason, captureMessageContent);
  }

  @Nullable
  static Value<?> convertMessageData(
      @Nullable StringBuilder text,
      @Nullable List<ToolUseBlock> toolCalls,
      int index,
      @Nullable String stopReason,
      boolean captureMessageContent) {
    Map<String, Value<?>> body = new HashMap<>();
    if (text != null) {
      body.put("content", Value.of(text.toString()));
    }
    if (toolCalls != null) {
      List<Value<?>> toolCallValues =
          toolCalls.stream()
              .map(tool -> convertToolCall(tool, captureMessageContent))
              .collect(toList());
      body.put("toolCalls", Value.of(toolCallValues));
    }
    if (stopReason != null) {
      body.put("finish_reason", Value.of(stopReason));
    }
    if (index >= 0) {
      body.put("index", Value.of(index));
    }
    return body.isEmpty() ? null : Value.of(body);
  }

  static Value<?> convertToolResult(ToolResultBlock toolResult, boolean captureMessageContent) {
    Map<String, Value<?>> body = new HashMap<>();
    body.put("id", Value.of(toolResult.toolUseId()));
    if (captureMessageContent) {
      StringBuilder text = new StringBuilder();
      for (ToolResultContentBlock toolContent : toolResult.content()) {
        if (toolContent.text() != null) {
          text.append(toolContent.text());
        }
        if (toolContent.json() != null) {
          text.append(serializeDocument(toolContent.json()));
        }
      }
      body.put("content", Value.of(text.toString()));
    }
    return Value.of(body);
  }

  private static Value<?> convertToolCall(ToolUseBlock toolCall, boolean captureMessageContent) {
    Map<String, Value<?>> body = new HashMap<>();
    body.put("id", Value.of(toolCall.toolUseId()));
    body.put("name", Value.of(toolCall.name()));
    body.put("type", Value.of("function"));
    if (captureMessageContent) {
      body.put("arguments", Value.of(serializeDocument(toolCall.input())));
    }
    return Value.of(body);
  }

  private static String serializeDocument(Document document) {
    SdkJsonGenerator generator = new SdkJsonGenerator(jsonFactory, "application/json");
    DocumentTypeJsonMarshaller marshaller = new DocumentTypeJsonMarshaller(generator);
    document.accept(marshaller);
    return new String(generator.getBytes(), UTF_8);
  }

  private BedrockMessageConverter() {}
}
