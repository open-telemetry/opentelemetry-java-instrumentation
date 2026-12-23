/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;
import static java.util.stream.Collectors.toList;

import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionCreateParams.ResponseFormat;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiAttributesGetter;
import java.util.Collections;
import java.util.List;
import javax.annotation.Nullable;

final class ChatAttributesGetter
    implements GenAiAttributesGetter<ChatCompletionRequest, ChatCompletion> {

  ChatAttributesGetter() {}

  @Override
  public String getOperationName(ChatCompletionRequest request) {
    return GenAiAttributes.GenAiOperationNameIncubatingValues.CHAT;
  }

  @Override
  public String getSystem(ChatCompletionRequest request) {
    return GenAiAttributes.GenAiProviderNameIncubatingValues.OPENAI;
  }

  @Nullable
  @Override
  public String getErrorType(
      ChatCompletionRequest request, @Nullable ChatCompletion response, @Nullable Throwable error) {
    return OpenAiErrorType.getErrorType(error);
  }

  @Nullable
  @Override
  public String getRequestModel(ChatCompletionRequest request) {
    return request
        .getRequest()
        ._model()
        .asKnown()
        .flatMap(model -> model._value().asString())
        .orElse(null);
  }

  @Nullable
  @Override
  public String getOutputType(ChatCompletionRequest request) {
    ResponseFormat format = request.getRequest()._responseFormat().asKnown().orElse(null);
    if (format == null) {
      return null;
    }
    if (format.isText()) {
      return "text";
    }
    if (format.isJsonObject() || format.isJsonSchema()) {
      return "json";
    }
    return null;
  }

  @Nullable
  @Override
  public Long getRequestChoiceCount(ChatCompletionRequest request) {
    return request.getRequest()._n().asKnown().orElse(null);
  }

  @Override
  public boolean isRequestStreaming(ChatCompletionRequest request) {
    return request.isStreaming();
  }

  @Nullable
  @Override
  public Long getRequestSeed(ChatCompletionRequest request) {
    return request.getRequest()._seed().asKnown().orElse(null);
  }

  @Nullable
  @Override
  public List<String> getRequestEncodingFormats(ChatCompletionRequest request) {
    return null;
  }

  @Nullable
  @Override
  public Double getRequestFrequencyPenalty(ChatCompletionRequest request) {
    return request.getRequest()._frequencyPenalty().asKnown().orElse(null);
  }

  @Nullable
  @Override
  public Long getRequestMaxTokens(ChatCompletionRequest request) {
    return request.getRequest()._maxCompletionTokens().asKnown().orElse(null);
  }

  @Nullable
  @Override
  public Double getRequestPresencePenalty(ChatCompletionRequest request) {
    return request.getRequest()._presencePenalty().asKnown().orElse(null);
  }

  @Nullable
  @Override
  public List<String> getRequestStopSequences(ChatCompletionRequest request) {
    return request
        .getRequest()
        ._stop()
        .asKnown()
        .map(s -> {
          if (s.isString()) {
            return singletonList(s.asString());
          }
          if (s.isStrings()) {
            return s.asStrings();
          }
          return null;
        })
        .orElse(null);
  }

  @Nullable
  @Override
  public Double getRequestTemperature(ChatCompletionRequest request) {
    return request.getRequest()._temperature().asKnown().orElse(null);
  }

  @Nullable
  @Override
  public Double getRequestTopK(ChatCompletionRequest request) {
    return null;
  }

  @Nullable
  @Override
  public Double getRequestTopP(ChatCompletionRequest request) {
    return request.getRequest()._topP().asKnown().orElse(null);
  }

  @Override
  public List<String> getResponseFinishReasons(
      ChatCompletionRequest request, @Nullable ChatCompletion response) {
    if (response == null) {
      return emptyList();
    }
    // A streamed response closed before a choice's finish reason arrives has no finish reason for
    // that choice. Report "error" to keep the entries aligned with the choices.
    return response
        ._choices()
        .asKnown()
        .map(choices ->
            choices.stream()
                .map(choice ->
                    choice
                        ._finishReason()
                        .asKnown()
                        .flatMap(r -> r._value().asString())
                        .orElse("error"))
                .collect(toList()))
        .orElseGet(Collections::emptyList);
  }

  @Override
  @Nullable
  public String getResponseId(ChatCompletionRequest request, @Nullable ChatCompletion response) {
    if (response == null) {
      return null;
    }
    return response._id().asKnown().orElse(null);
  }

  @Override
  @Nullable
  public String getResponseModel(ChatCompletionRequest request, @Nullable ChatCompletion response) {
    if (response == null) {
      return null;
    }
    return response._model().asKnown().orElse(null);
  }

  @Override
  @Nullable
  public Long getUsageInputTokens(
      ChatCompletionRequest request, @Nullable ChatCompletion response) {
    if (response == null) {
      return null;
    }
    return response
        ._usage()
        .asKnown()
        .flatMap(usage -> usage._promptTokens().asKnown())
        .orElse(null);
  }

  @Override
  @Nullable
  public Long getUsageCacheReadInputTokens(
      ChatCompletionRequest request, @Nullable ChatCompletion response) {
    if (response == null) {
      return null;
    }
    return response
        ._usage()
        .asKnown()
        .flatMap(usage -> usage._promptTokensDetails().asKnown())
        .flatMap(details -> details._cachedTokens().asKnown())
        .orElse(null);
  }

  @Override
  @Nullable
  public Long getUsageOutputTokens(
      ChatCompletionRequest request, @Nullable ChatCompletion response) {
    if (response == null) {
      return null;
    }
    return response
        ._usage()
        .asKnown()
        .flatMap(usage -> usage._completionTokens().asKnown())
        .orElse(null);
  }

  @Override
  @Nullable
  public Long getUsageReasoningOutputTokens(
      ChatCompletionRequest request, @Nullable ChatCompletion response) {
    if (response == null) {
      return null;
    }
    return response
        ._usage()
        .asKnown()
        .flatMap(usage -> usage._completionTokensDetails().asKnown())
        .flatMap(details -> details._reasoningTokens().asKnown())
        .orElse(null);
  }
}
