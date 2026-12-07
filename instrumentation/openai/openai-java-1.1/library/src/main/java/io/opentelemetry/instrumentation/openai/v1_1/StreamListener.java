/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import static java.util.stream.Collectors.toList;

import com.openai.core.JsonField;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionChunk;
import com.openai.models.completions.CompletionUsage;
import io.opentelemetry.api.logs.Logger;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nullable;

final class StreamListener implements ChunkListener<ChatCompletionChunk> {

  private final Context context;
  private final ChatCompletionRequest request;
  private final Map<Long, StreamedMessageBuffer> choiceBuffers;

  private final Instrumenter<ChatCompletionRequest, ChatCompletion> instrumenter;
  private final Logger eventLogger;
  private final boolean captureMessageContent;
  private final boolean newSpan;
  private final AtomicBoolean hasEnded;

  @Nullable private CompletionUsage usage;
  @Nullable private String model;
  @Nullable private String responseId;
  private boolean receivedChunk;

  StreamListener(
      Context context,
      ChatCompletionRequest request,
      Instrumenter<ChatCompletionRequest, ChatCompletion> instrumenter,
      Logger eventLogger,
      boolean captureMessageContent,
      boolean newSpan) {
    this.context = context;
    this.request = request;
    this.instrumenter = instrumenter;
    this.eventLogger = eventLogger;
    this.captureMessageContent = captureMessageContent;
    this.newSpan = newSpan;
    choiceBuffers = new TreeMap<>();
    hasEnded = new AtomicBoolean();
  }

  @Override
  public void onChunk(ChatCompletionChunk chunk) {
    receivedChunk = true;
    chunk._model().asKnown().ifPresent(value -> model = value);
    chunk._id().asKnown().ifPresent(value -> responseId = value);
    chunk._usage().asKnown().ifPresent(u -> usage = u);

    List<ChatCompletionChunk.Choice> choices = chunk._choices().asKnown().orElse(null);
    if (choices == null) {
      return;
    }
    for (ChatCompletionChunk.Choice choice : choices) {
      Long index = choice._index().asKnown().orElse(null);
      if (index == null) {
        continue;
      }
      StreamedMessageBuffer buffer =
          choiceBuffers.computeIfAbsent(
              index, key -> new StreamedMessageBuffer(key, captureMessageContent));
      choice._delta().asKnown().ifPresent(buffer::append);
      String finishReason =
          choice
              ._finishReason()
              .asKnown()
              .flatMap(reason -> reason._value().asString())
              .orElse(null);
      if (finishReason != null) {
        buffer.finishReason = finishReason;

        // message has ended, let's emit
        ChatCompletionEventsHelper.emitCompletionLogEvent(
            context, eventLogger, index, buffer.finishReason, buffer.toEventBody());
      }
    }
  }

  @Override
  public void endSpan(@Nullable Throwable error) {
    // Use an atomic operation since close() type of methods are exposed to the user
    // and can come from any thread.
    if (!hasEnded.compareAndSet(false, true)) {
      return;
    }

    if (!receivedChunk) {
      // Only happens if we got no chunks, so we have no response.
      if (newSpan) {
        instrumenter.end(context, request, null, error);
      }
      return;
    }

    ChatCompletion.Builder result =
        ChatCompletion.builder()
            .created(0)
            .model(JsonField.ofNullable(model))
            .id(JsonField.ofNullable(responseId))
            .choices(
                choiceBuffers.values().stream()
                    .map(StreamedMessageBuffer::toChoice)
                    .collect(toList()));

    if (usage != null) {
      result.usage(usage);
    }

    if (newSpan) {
      instrumenter.end(context, request, result.build(), error);
    }
  }
}
