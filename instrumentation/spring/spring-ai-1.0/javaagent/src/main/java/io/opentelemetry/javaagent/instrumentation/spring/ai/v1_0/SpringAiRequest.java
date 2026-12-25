/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nullable;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;

class SpringAiRequest {
  private static final ContextKey<RequestSpan> requestSpanKey =
      ContextKey.named("spring-ai-request");

  private final Prompt prompt;
  private final Object chatModel;
  @Nullable private final ChatOptions defaultOptions;
  private final String provider;
  private final boolean streaming;

  static SpringAiRequest create(Prompt prompt, Object chatModel, boolean streaming) {
    ChatOptions defaultOptions =
        chatModel instanceof ChatModel model ? model.getDefaultOptions() : null;
    return new SpringAiRequest(prompt, chatModel, defaultOptions, streaming);
  }

  private SpringAiRequest(
      Prompt prompt, Object chatModel, @Nullable ChatOptions defaultOptions, boolean streaming) {
    this.prompt = prompt;
    this.chatModel = chatModel;
    this.defaultOptions = defaultOptions;
    this.provider = providerName(chatModel.getClass().getName());
    this.streaming = streaming;
  }

  Context withRequestSpan(Context context) {
    Span span = Span.fromContext(context);
    return span.isRecording()
        ? context.with(requestSpanKey, new RequestSpan(chatModel, streaming, span))
        : context;
  }

  @Nullable
  static Span spanForInitialProviderRequest(Object chatModel, boolean streaming) {
    Context context = Context.current();
    RequestSpan requestSpan = context.get(requestSpanKey);
    if (requestSpan == null
        || requestSpan.chatModel != chatModel
        || requestSpan.streaming != streaming
        || requestSpan.span != Span.fromContext(context)
        || !requestSpan.span.isRecording()
        || !requestSpan.initialRequest.compareAndSet(false, true)) {
      return null;
    }
    return requestSpan.span;
  }

  Prompt prompt() {
    return prompt;
  }

  String provider() {
    return provider;
  }

  boolean streaming() {
    return streaming;
  }

  @Nullable
  String model() {
    ChatOptions options = prompt.getOptions();
    String model = options == null ? null : options.getModel();
    return model != null || defaultOptions == null ? model : defaultOptions.getModel();
  }

  @Nullable
  Double frequencyPenalty() {
    ChatOptions options = prompt.getOptions();
    Double value = options == null ? null : options.getFrequencyPenalty();
    return value != null || defaultOptions == null ? value : defaultOptions.getFrequencyPenalty();
  }

  @Nullable
  Integer maxTokens() {
    ChatOptions options = prompt.getOptions();
    Integer value = options == null ? null : options.getMaxTokens();
    return value != null || defaultOptions == null ? value : defaultOptions.getMaxTokens();
  }

  @Nullable
  Double presencePenalty() {
    ChatOptions options = prompt.getOptions();
    Double value = options == null ? null : options.getPresencePenalty();
    return value != null || defaultOptions == null ? value : defaultOptions.getPresencePenalty();
  }

  @Nullable
  List<String> stopSequences() {
    ChatOptions options = prompt.getOptions();
    List<String> value = options == null ? null : options.getStopSequences();
    return value != null || defaultOptions == null ? value : defaultOptions.getStopSequences();
  }

  @Nullable
  Double temperature() {
    ChatOptions options = prompt.getOptions();
    Double value = options == null ? null : options.getTemperature();
    return value != null || defaultOptions == null ? value : defaultOptions.getTemperature();
  }

  @Nullable
  Double topP() {
    ChatOptions options = prompt.getOptions();
    Double value = options == null ? null : options.getTopP();
    return value != null || defaultOptions == null ? value : defaultOptions.getTopP();
  }

  // visible for testing
  static String providerName(String className) {
    String lowerClassName = className.toLowerCase(Locale.ROOT);
    if (lowerClassName.contains(".azure.openai.")
        || lowerClassName.contains("azureopenaichatmodel")) {
      return "azure.ai.openai";
    }
    if (lowerClassName.contains(".bedrock.")) {
      return "aws.bedrock";
    }
    if (lowerClassName.contains(".vertexai.")) {
      return "gcp.vertex_ai";
    }
    if (lowerClassName.contains(".google.genai.")) {
      return "gcp.gemini";
    }
    if (lowerClassName.contains(".anthropic.")) {
      return "anthropic";
    }
    if (lowerClassName.contains(".deepseek.")) {
      return "deepseek";
    }
    if (lowerClassName.contains(".mistralai.")) {
      return "mistral_ai";
    }
    if (lowerClassName.contains(".moonshot.")) {
      return "moonshot_ai";
    }
    if (lowerClassName.contains(".openai.")) {
      return "openai";
    }
    if (lowerClassName.contains(".watsonx.")) {
      return "ibm.watsonx.ai";
    }

    int packageMarker = className.lastIndexOf('.');
    if (packageMarker >= 0) {
      className = className.substring(packageMarker + 1);
    }
    int proxyMarker = className.indexOf('$');
    if (proxyMarker >= 0) {
      className = className.substring(0, proxyMarker);
    }
    if (className.endsWith("ChatModel")) {
      className = className.substring(0, className.length() - "ChatModel".length());
    }
    return className.isEmpty() ? "spring-ai" : className.toLowerCase(Locale.ROOT);
  }

  private static final class RequestSpan {
    private final Object chatModel;
    private final boolean streaming;
    private final Span span;
    // Tool calls can build follow-up requests on the same span.
    private final AtomicBoolean initialRequest = new AtomicBoolean();

    private RequestSpan(Object chatModel, boolean streaming, Span span) {
      this.chatModel = chatModel;
      this.streaming = streaming;
      this.span = span;
    }
  }
}
