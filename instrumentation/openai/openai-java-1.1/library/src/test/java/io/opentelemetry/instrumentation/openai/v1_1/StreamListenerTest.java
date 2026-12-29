/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import static java.util.Collections.emptyList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.openai.core.ObjectMappers;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionChunk;
import com.openai.models.chat.completions.ChatCompletionCreateParams;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.common.KeyValue;
import io.opentelemetry.api.common.Value;
import io.opentelemetry.api.logs.LogRecordBuilder;
import io.opentelemetry.api.logs.Logger;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

@SuppressWarnings("unchecked")
class StreamListenerTest {

  @Test
  void retainsValuesWhenLaterChunksOmitThem() throws JsonProcessingException {
    ChatCompletion response =
        collect(
            "{\"model\":\"model\",\"id\":\"id\",\"choices\":[],"
                + "\"usage\":{\"prompt_tokens\":12,\"completion_tokens\":3,\"total_tokens\":15}}");

    assertThat(response._model().asKnown()).contains("model");
    assertThat(response._id().asKnown()).contains("id");
    assertThat(response._usage().asKnown().get()._promptTokens().asKnown()).contains(12L);
    assertThat(response._usage().asKnown().get()._completionTokens().asKnown()).contains(3L);
  }

  @Test
  void retainsMetadataWhenChoicesAreMissing() throws JsonProcessingException {
    ChatCompletion response =
        collect(
            "{\"model\":\"model\",\"id\":\"id\","
                + "\"usage\":{\"prompt_tokens\":12,\"completion_tokens\":3,\"total_tokens\":15}}");

    assertThat(response._model().asKnown()).contains("model");
    assertThat(response._id().asKnown()).contains("id");
    assertThat(response._usage().asKnown().get()._promptTokens().asKnown()).contains(12L);
    assertThat(response._usage().asKnown().get()._completionTokens().asKnown()).contains(3L);
    assertThat(response._choices().asKnown().get()).isEmpty();
  }

  @Test
  void retainsPartialResponseWhenIdOrModelIsMissing() throws JsonProcessingException {
    for (String metadata : new String[] {"\"model\":\"model\",", "\"id\":\"id\","}) {
      Logger eventLogger = mock(Logger.class);
      LogRecordBuilder logRecord = mock(LogRecordBuilder.class, RETURNS_SELF);
      when(eventLogger.logRecordBuilder()).thenReturn(logRecord);
      ChatCompletion response =
          collect(
              "{"
                  + metadata
                  + "\"choices\":[{\"index\":0,\"delta\":{\"content\":\"hello\"},"
                  + "\"finish_reason\":\"stop\"}],"
                  + "\"usage\":{\"prompt_tokens\":12,\"completion_tokens\":3,"
                  + "\"total_tokens\":15}}",
              eventLogger);

      assertThat(response._model().asKnown().orElse(null))
          .isEqualTo(metadata.contains("model") ? "model" : null);
      assertThat(response._id().asKnown().orElse(null))
          .isEqualTo(metadata.contains("id") ? "id" : null);
      assertThat(response._usage().asKnown().get()._promptTokens().asKnown()).contains(12L);
      assertThat(response._usage().asKnown().get()._completionTokens().asKnown()).contains(3L);
      assertThat(response._choices().asKnown().get()).hasSize(1);
      assertThat(
              response._choices().asKnown().get().get(0)._finishReason().asKnown().get().asString())
          .isEqualTo("stop");
      verify(logRecord)
          .setBody(
              Value.of(
                  KeyValue.of("finish_reason", Value.of("stop")),
                  KeyValue.of("index", Value.of(0L)),
                  KeyValue.of("message", Value.of(KeyValue.of("content", Value.of("hello"))))));
      verify(logRecord).emit();
    }
  }

  @Test
  void noChunksHaveNoResponse() {
    Context context = Context.root();
    ChatCompletionRequest request = request();
    Instrumenter<ChatCompletionRequest, ChatCompletion> instrumenter = mock(Instrumenter.class);
    StreamListener listener =
        new StreamListener(
            context,
            request,
            instrumenter,
            OpenTelemetry.noop().getLogsBridge().get("test"),
            true,
            true);

    listener.endSpan(null);

    verify(instrumenter).end(context, request, null, null);
  }

  @Test
  void emitsOnlyFinishedChoicesBeforeStreamEnds() throws JsonProcessingException {
    Context context = Context.root();
    ChatCompletionRequest request = request();
    Instrumenter<ChatCompletionRequest, ChatCompletion> instrumenter = mock(Instrumenter.class);
    Logger eventLogger = mock(Logger.class);
    LogRecordBuilder logRecord = mock(LogRecordBuilder.class, RETURNS_SELF);
    when(eventLogger.logRecordBuilder()).thenReturn(logRecord);
    StreamListener listener =
        new StreamListener(context, request, instrumenter, eventLogger, true, true);

    listener.onChunk(
        parse(
            "{\"choices\":[{\"index\":0,\"delta\":{\"content\":\"unfinished\"}},"
                + "{\"index\":1,\"delta\":{\"tool_calls\":[]}}]}"));
    verifyNoInteractions(eventLogger);

    listener.onChunk(parse("{\"choices\":[{\"index\":1,\"finish_reason\":\"stop\"}]}"));
    verify(eventLogger).logRecordBuilder();
    verify(logRecord)
        .setBody(
            Value.of(
                KeyValue.of("finish_reason", Value.of("stop")),
                KeyValue.of("index", Value.of(1L)),
                KeyValue.of(
                    "message", Value.of(KeyValue.of("tool_calls", Value.of(emptyList()))))));
    verify(logRecord).emit();

    listener.endSpan(null);
    verifyNoMoreInteractions(eventLogger);
  }

  private static ChatCompletion collect(String firstChunk) throws JsonProcessingException {
    return collect(firstChunk, OpenTelemetry.noop().getLogsBridge().get("test"));
  }

  private static ChatCompletion collect(String firstChunk, Logger eventLogger)
      throws JsonProcessingException {
    Context context = Context.root();
    ChatCompletionRequest request = request();
    Instrumenter<ChatCompletionRequest, ChatCompletion> instrumenter = mock(Instrumenter.class);
    StreamListener listener =
        new StreamListener(context, request, instrumenter, eventLogger, true, true);

    listener.onChunk(parse(firstChunk));
    listener.onChunk(parse("{\"choices\":[]}"));
    listener.endSpan(null);

    ArgumentCaptor<ChatCompletion> response = ArgumentCaptor.forClass(ChatCompletion.class);
    verify(instrumenter).end(eq(context), eq(request), response.capture(), eq(null));
    return response.getValue();
  }

  private static ChatCompletionRequest request() {
    return ChatCompletionRequest.createStreaming(
        ChatCompletionCreateParams.builder().model("test").messages(emptyList()).build(),
        OpenAiServerAddress.EMPTY);
  }

  private static ChatCompletionChunk parse(String json) throws JsonProcessingException {
    return ObjectMappers.jsonMapper().readValue(json, ChatCompletionChunk.class);
  }
}
