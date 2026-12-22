/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static java.util.stream.Collectors.joining;
import static java.util.stream.Collectors.toList;

import com.openai.core.JsonField;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionAssistantMessageParam;
import com.openai.models.chat.completions.ChatCompletionContentPartText;
import com.openai.models.chat.completions.ChatCompletionCreateParams;
import com.openai.models.chat.completions.ChatCompletionDeveloperMessageParam;
import com.openai.models.chat.completions.ChatCompletionMessage;
import com.openai.models.chat.completions.ChatCompletionMessageParam;
import com.openai.models.chat.completions.ChatCompletionMessageToolCall;
import com.openai.models.chat.completions.ChatCompletionSystemMessageParam;
import com.openai.models.chat.completions.ChatCompletionToolMessageParam;
import com.openai.models.chat.completions.ChatCompletionUserMessageParam;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Value;
import io.opentelemetry.api.logs.LogRecordBuilder;
import io.opentelemetry.api.logs.Logger;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.openai.v1_1.StreamedMessageBuffer.ToolCallBuffer;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import javax.annotation.Nullable;

final class ChatCompletionEventsHelper {

  // copied from EventIncubatingAttributes
  private static final AttributeKey<String> EVENT_NAME = stringKey("event.name");

  // copied from GenAiIncubatingAttributes
  private static final AttributeKey<String> GEN_AI_PROVIDER_NAME =
      stringKey("gen_ai.provider.name");

  static void emitPromptLogEvents(
      Context context,
      Logger eventLogger,
      ChatCompletionCreateParams request,
      boolean captureMessageContent) {
    List<ChatCompletionMessageParam> messages = request._messages().asKnown().orElse(null);
    if (messages == null) {
      return;
    }
    for (ChatCompletionMessageParam msg : messages) {
      String eventType;
      Map<String, Value<?>> body = new HashMap<>();
      if (msg.isSystem()) {
        eventType = "gen_ai.system.message";
        if (captureMessageContent) {
          msg.asSystem()
              ._content()
              .asKnown()
              .ifPresent(content -> body.put("content", Value.of(contentToString(content))));
        }
      } else if (msg.isDeveloper()) {
        eventType = "gen_ai.system.message";
        body.put("role", Value.of("developer"));
        if (captureMessageContent) {
          msg.asDeveloper()
              ._content()
              .asKnown()
              .ifPresent(content -> body.put("content", Value.of(contentToString(content))));
        }
      } else if (msg.isUser()) {
        eventType = "gen_ai.user.message";
        if (captureMessageContent) {
          msg.asUser()
              ._content()
              .asKnown()
              .ifPresent(content -> body.put("content", Value.of(contentToString(content))));
        }
      } else if (msg.isAssistant()) {
        ChatCompletionAssistantMessageParam assistantMsg = msg.asAssistant();
        eventType = "gen_ai.assistant.message";
        if (captureMessageContent) {
          assistantMsg
              ._content()
              .asKnown()
              .ifPresent(content -> body.put("content", Value.of(contentToString(content))));
        }
        assistantMsg
            ._toolCalls()
            .asKnown()
            .ifPresent(toolCalls -> {
              List<Value<?>> toolCallsJson =
                  toolCalls.stream()
                      .map(call -> buildToolCallEventObject(call, captureMessageContent))
                      .collect(toList());
              body.put("tool_calls", Value.of(toolCallsJson));
            });
      } else if (msg.isTool()) {
        ChatCompletionToolMessageParam toolMsg = msg.asTool();
        eventType = "gen_ai.tool.message";
        if (captureMessageContent) {
          toolMsg
              ._content()
              .asKnown()
              .ifPresent(content -> body.put("content", Value.of(contentToString(content))));
        }
        toolMsg._toolCallId().asKnown().ifPresent(id -> body.put("id", Value.of(id)));
      } else {
        continue;
      }
      LogRecordBuilder event = newEvent(eventLogger, eventType).setContext(context);
      if (!body.isEmpty()) {
        event.setBody(Value.of(body));
      }
      event.emit();
    }
  }

  private static String contentToString(ChatCompletionToolMessageParam.Content content) {
    if (content.isText()) {
      return content.asText();
    } else if (content.isArrayOfContentParts()) {
      return joinContentParts(content.asArrayOfContentParts());
    } else {
      return "";
    }
  }

  private static String contentToString(ChatCompletionAssistantMessageParam.Content content) {
    if (content.isText()) {
      return content.asText();
    } else if (content.isArrayOfContentParts()) {
      return content.asArrayOfContentParts().stream()
          .map(part -> {
            if (part.isText()) {
              return part.asText()._text().asKnown().orElse(null);
            }
            if (part.isRefusal()) {
              return part.asRefusal()._refusal().asKnown().orElse(null);
            }
            return null;
          })
          .filter(Objects::nonNull)
          .collect(joining());
    } else {
      return "";
    }
  }

  private static String contentToString(ChatCompletionSystemMessageParam.Content content) {
    if (content.isText()) {
      return content.asText();
    } else if (content.isArrayOfContentParts()) {
      return joinContentParts(content.asArrayOfContentParts());
    } else {
      return "";
    }
  }

  private static String contentToString(ChatCompletionDeveloperMessageParam.Content content) {
    if (content.isText()) {
      return content.asText();
    } else if (content.isArrayOfContentParts()) {
      return joinContentParts(content.asArrayOfContentParts());
    } else {
      return "";
    }
  }

  private static String contentToString(ChatCompletionUserMessageParam.Content content) {
    if (content.isText()) {
      return content.asText();
    } else if (content.isArrayOfContentParts()) {
      return content.asArrayOfContentParts().stream()
          .map(part -> part.isText() ? part.asText()._text().asKnown().orElse(null) : null)
          .filter(Objects::nonNull)
          .collect(joining());
    } else {
      return "";
    }
  }

  private static String joinContentParts(List<ChatCompletionContentPartText> contentParts) {
    return contentParts.stream()
        .map(part -> part._text().asKnown().orElse(null))
        .filter(Objects::nonNull)
        .collect(joining());
  }

  static void emitCompletionLogEvents(
      Context context,
      Logger eventLogger,
      ChatCompletion completion,
      boolean captureMessageContent) {
    List<ChatCompletion.Choice> choices = completion._choices().asKnown().orElse(null);
    if (choices == null) {
      return;
    }
    for (ChatCompletion.Choice choice : choices) {
      ChatCompletionMessage choiceMsg = choice._message().asKnown().orElse(null);
      Map<String, Value<?>> message = new HashMap<>();
      if (choiceMsg != null) {
        if (captureMessageContent) {
          choiceMsg
              ._content()
              .asKnown()
              .ifPresent(content -> message.put("content", Value.of(content)));
        }
        choiceMsg
            ._toolCalls()
            .asKnown()
            .ifPresent(toolCalls -> {
              message.put(
                  "tool_calls",
                  Value.of(
                      toolCalls.stream()
                          .map(call -> buildToolCallEventObject(call, captureMessageContent))
                          .collect(toList())));
            });
      }
      emitCompletionLogEvent(
          context,
          eventLogger,
          choice._index().asKnown().orElse(null),
          choice
              ._finishReason()
              .asKnown()
              .flatMap(reason -> reason._value().asString())
              .orElse(null),
          choiceMsg == null ? null : Value.of(message));
    }
  }

  static void emitStreamedCompletionLogEvent(
      Context context,
      Logger eventLogger,
      Long index,
      String finishReason,
      StreamedMessageBuffer buffer) {
    Map<String, Value<?>> message = new HashMap<>();
    String content = buffer.content();
    if (content != null) {
      message.put("content", Value.of(content));
    }
    Collection<ToolCallBuffer> toolCalls = buffer.toolCalls();
    if (toolCalls != null) {
      message.put(
          "tool_calls",
          Value.of(
              toolCalls.stream()
                  .map(ChatCompletionEventsHelper::buildToolCallEventObject)
                  .collect(toList())));
    }
    emitCompletionLogEvent(context, eventLogger, index, finishReason, Value.of(message));
  }

  private static void emitCompletionLogEvent(
      Context context,
      Logger eventLogger,
      @Nullable Long index,
      @Nullable String finishReason,
      @Nullable Value<?> eventMessageObject) {
    Map<String, Value<?>> body = new HashMap<>();
    if (finishReason != null) {
      body.put("finish_reason", Value.of(finishReason));
    }
    if (index != null) {
      body.put("index", Value.of(index));
    }
    if (eventMessageObject != null) {
      body.put("message", eventMessageObject);
    }
    newEvent(eventLogger, "gen_ai.choice").setContext(context).setBody(Value.of(body)).emit();
  }

  private static LogRecordBuilder newEvent(Logger eventLogger, String name) {
    return eventLogger
        .logRecordBuilder()
        .setAttribute(EVENT_NAME, name)
        .setAttribute(GEN_AI_PROVIDER_NAME, "openai");
  }

  private static Value<?> buildToolCallEventObject(
      ChatCompletionMessageToolCall call, boolean captureMessageContent) {
    Map<String, Value<?>> result = new HashMap<>();
    FunctionAccess functionAccess = getFunctionAccess(call);
    if (functionAccess != null) {
      String id = functionAccess.id();
      if (id != null) {
        result.put("id", Value.of(id));
      }
      result.put("type", Value.of("function")); // "function" is the only currently supported type
      result.put("function", buildFunctionEventObject(functionAccess, captureMessageContent));
    }
    return Value.of(result);
  }

  private static Value<?> buildToolCallEventObject(ToolCallBuffer call) {
    Map<String, Value<?>> result = new HashMap<>();
    String id = call.id();
    if (id != null) {
      result.put("id", Value.of(id));
    }
    String type = call.type();
    if (type != null) {
      result.put("type", Value.of(type));
    }

    Map<String, Value<?>> function = new HashMap<>();
    String name = call.functionName();
    if (name != null) {
      function.put("name", Value.of(name));
    }
    String arguments = call.functionArguments();
    if (arguments != null) {
      function.put("arguments", Value.of(arguments));
    }
    result.put("function", Value.of(function));
    return Value.of(result);
  }

  private static Value<?> buildFunctionEventObject(
      FunctionAccess functionAccess, boolean captureMessageContent) {
    Map<String, Value<?>> result = new HashMap<>();
    String name = functionAccess.name();
    if (name != null) {
      result.put("name", Value.of(name));
    }
    if (captureMessageContent) {
      String arguments = functionAccess.arguments();
      if (arguments != null) {
        result.put("arguments", Value.of(arguments));
      }
    }
    return Value.of(result);
  }

  @Nullable
  private static FunctionAccess getFunctionAccess(ChatCompletionMessageToolCall call) {
    if (V1FunctionAccess.isAvailable()) {
      return V1FunctionAccess.create(call);
    }
    if (V3FunctionAccess.isAvailable()) {
      return V3FunctionAccess.create(call);
    }

    return null;
  }

  private interface FunctionAccess {
    @Nullable
    String id();

    @Nullable
    String name();

    @Nullable
    String arguments();
  }

  @Nullable
  private static String invokeStringFieldHandle(
      @Nullable MethodHandle methodHandle, Object object) {
    if (methodHandle == null) {
      return null;
    }

    try {
      return ((JsonField<?>) methodHandle.invoke(object)).asString().orElse(null);
    } catch (Throwable ignored) {
      return null;
    }
  }

  @Nullable
  private static Object invokeKnownFieldHandle(@Nullable MethodHandle methodHandle, Object object) {
    if (methodHandle == null) {
      return null;
    }

    try {
      return ((JsonField<?>) methodHandle.invoke(object)).asKnown().orElse(null);
    } catch (Throwable ignored) {
      return null;
    }
  }

  private static class V1FunctionAccess implements FunctionAccess {
    @Nullable private static final MethodHandle ID_HANDLE;
    @Nullable private static final MethodHandle FUNCTION_HANDLE;
    @Nullable private static final MethodHandle NAME_HANDLE;
    @Nullable private static final MethodHandle ARGUMENTS_HANDLE;

    static {
      MethodHandle id;
      MethodHandle function;
      MethodHandle name;
      MethodHandle arguments;

      try {
        MethodHandles.Lookup lookup = MethodHandles.lookup();
        id =
            lookup.findVirtual(
                ChatCompletionMessageToolCall.class, "_id", MethodType.methodType(JsonField.class));
        Class<?> functionClass =
            Class.forName(
                "com.openai.models.chat.completions.ChatCompletionMessageToolCall$Function",
                false,
                ChatCompletionMessageToolCall.class.getClassLoader());
        function =
            lookup.findVirtual(
                ChatCompletionMessageToolCall.class,
                "_function",
                MethodType.methodType(JsonField.class));
        name = lookup.findVirtual(functionClass, "_name", MethodType.methodType(JsonField.class));
        arguments =
            lookup.findVirtual(functionClass, "_arguments", MethodType.methodType(JsonField.class));
      } catch (Exception ignored) {
        id = null;
        function = null;
        name = null;
        arguments = null;
      }
      ID_HANDLE = id;
      FUNCTION_HANDLE = function;
      NAME_HANDLE = name;
      ARGUMENTS_HANDLE = arguments;
    }

    private final ChatCompletionMessageToolCall toolCall;
    private final Object function;

    V1FunctionAccess(ChatCompletionMessageToolCall toolCall, Object function) {
      this.toolCall = toolCall;
      this.function = function;
    }

    @Nullable
    static FunctionAccess create(ChatCompletionMessageToolCall toolCall) {
      Object function = invokeKnownFieldHandle(FUNCTION_HANDLE, toolCall);
      if (function == null) {
        return null;
      }
      return new V1FunctionAccess(toolCall, function);
    }

    static boolean isAvailable() {
      return ID_HANDLE != null;
    }

    @Override
    @Nullable
    public String id() {
      return invokeStringFieldHandle(ID_HANDLE, toolCall);
    }

    @Override
    @Nullable
    public String name() {
      return invokeStringFieldHandle(NAME_HANDLE, function);
    }

    @Override
    @Nullable
    public String arguments() {
      return invokeStringFieldHandle(ARGUMENTS_HANDLE, function);
    }
  }

  private static class V3FunctionAccess implements FunctionAccess {
    @Nullable private static final MethodHandle FUNCTION_TOOL_CALL_HANDLE;
    @Nullable private static final MethodHandle ID_HANDLE;
    @Nullable private static final MethodHandle FUNCTION_HANDLE;
    @Nullable private static final MethodHandle NAME_HANDLE;
    @Nullable private static final MethodHandle ARGUMENTS_HANDLE;

    static {
      MethodHandle functionToolCall;
      MethodHandle id;
      MethodHandle function;
      MethodHandle name;
      MethodHandle arguments;

      try {
        MethodHandles.Lookup lookup = MethodHandles.lookup();
        functionToolCall =
            lookup.findVirtual(
                ChatCompletionMessageToolCall.class,
                "function",
                MethodType.methodType(Optional.class));
        Class<?> functionToolCallClass =
            Class.forName(
                "com.openai.models.chat.completions.ChatCompletionMessageFunctionToolCall",
                false,
                ChatCompletionMessageToolCall.class.getClassLoader());
        id =
            lookup.findVirtual(
                functionToolCallClass, "_id", MethodType.methodType(JsonField.class));
        Class<?> functionClass =
            Class.forName(
                "com.openai.models.chat.completions.ChatCompletionMessageFunctionToolCall$Function",
                false,
                functionToolCallClass.getClassLoader());
        function =
            lookup.findVirtual(
                functionToolCallClass, "_function", MethodType.methodType(JsonField.class));
        name = lookup.findVirtual(functionClass, "_name", MethodType.methodType(JsonField.class));
        arguments =
            lookup.findVirtual(functionClass, "_arguments", MethodType.methodType(JsonField.class));
      } catch (Exception ignored) {
        functionToolCall = null;
        id = null;
        function = null;
        name = null;
        arguments = null;
      }
      FUNCTION_TOOL_CALL_HANDLE = functionToolCall;
      ID_HANDLE = id;
      FUNCTION_HANDLE = function;
      NAME_HANDLE = name;
      ARGUMENTS_HANDLE = arguments;
    }

    private final Object functionToolCall;
    private final Object function;

    V3FunctionAccess(Object functionToolCall, Object function) {
      this.functionToolCall = functionToolCall;
      this.function = function;
    }

    @Nullable
    static FunctionAccess create(ChatCompletionMessageToolCall toolCall) {
      if (FUNCTION_TOOL_CALL_HANDLE == null || FUNCTION_HANDLE == null) {
        return null;
      }

      try {
        @SuppressWarnings("unchecked") // casting MethodHandle.invoke result
        Optional<Object> optional = (Optional<Object>) FUNCTION_TOOL_CALL_HANDLE.invoke(toolCall);
        if (!optional.isPresent()) {
          return null;
        }
        Object functionToolCall = optional.get();
        Object function = invokeKnownFieldHandle(FUNCTION_HANDLE, functionToolCall);
        if (function == null) {
          return null;
        }
        return new V3FunctionAccess(functionToolCall, function);
      } catch (Throwable ignored) {
        return null;
      }
    }

    static boolean isAvailable() {
      return ID_HANDLE != null;
    }

    @Override
    @Nullable
    public String id() {
      return invokeStringFieldHandle(ID_HANDLE, functionToolCall);
    }

    @Override
    @Nullable
    public String name() {
      return invokeStringFieldHandle(NAME_HANDLE, function);
    }

    @Override
    @Nullable
    public String arguments() {
      return invokeStringFieldHandle(ARGUMENTS_HANDLE, function);
    }
  }

  private ChatCompletionEventsHelper() {}
}
