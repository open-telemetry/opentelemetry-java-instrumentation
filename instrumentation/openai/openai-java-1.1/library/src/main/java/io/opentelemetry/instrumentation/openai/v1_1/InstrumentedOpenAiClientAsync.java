/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import com.openai.client.OpenAIClientAsync;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.embeddings.CreateEmbeddingResponse;
import io.opentelemetry.api.logs.Logger;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import java.lang.reflect.Method;

final class InstrumentedOpenAiClientAsync extends DelegatingInvocationHandler<OpenAIClientAsync> {

  private final Instrumenter<ChatCompletionRequest, ChatCompletion> chatInstrumenter;
  private final Instrumenter<EmbeddingRequest, CreateEmbeddingResponse> embeddingInstrumenter;
  private final Instrumenter<ResponseCreateRequest, OpenAiResponse> responsesInstrumenter;
  private final Logger eventLogger;
  private final boolean captureMessageContent;
  private final OpenAiServerAddress serverAddress;

  InstrumentedOpenAiClientAsync(
      OpenAIClientAsync delegate,
      Instrumenter<ChatCompletionRequest, ChatCompletion> chatInstrumenter,
      Instrumenter<EmbeddingRequest, CreateEmbeddingResponse> embeddingInstrumenter,
      Instrumenter<ResponseCreateRequest, OpenAiResponse> responsesInstrumenter,
      Logger eventLogger,
      boolean captureMessageContent) {
    super(delegate);
    this.chatInstrumenter = chatInstrumenter;
    this.embeddingInstrumenter = embeddingInstrumenter;
    this.responsesInstrumenter = responsesInstrumenter;
    this.eventLogger = eventLogger;
    this.captureMessageContent = captureMessageContent;
    this.serverAddress = OpenAiServerAddress.create(delegate);
  }

  @Override
  protected Class<OpenAIClientAsync> getProxyType() {
    return OpenAIClientAsync.class;
  }

  @Override
  protected OpenAIClientAsync wrap(OpenAIClientAsync delegate) {
    return new InstrumentedOpenAiClientAsync(
            delegate,
            chatInstrumenter,
            embeddingInstrumenter,
            responsesInstrumenter,
            eventLogger,
            captureMessageContent)
        .createProxy();
  }

  @Override
  public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
    String methodName = method.getName();
    Class<?>[] parameterTypes = method.getParameterTypes();
    if (methodName.equals("chat") && parameterTypes.length == 0) {
      return new InstrumentedChatServiceAsync(
              delegate.chat(), chatInstrumenter, eventLogger, captureMessageContent, serverAddress)
          .createProxy();
    }
    if (methodName.equals("responses") && parameterTypes.length == 0) {
      return new InstrumentedResponseServiceAsync(
              delegate.responses(), responsesInstrumenter, serverAddress)
          .createProxy();
    }
    if (methodName.equals("embeddings") && parameterTypes.length == 0) {
      return new InstrumentedEmbeddingServiceAsync(
              delegate.embeddings(), embeddingInstrumenter, serverAddress)
          .createProxy();
    }
    if (methodName.equals("sync") && parameterTypes.length == 0) {
      return new InstrumentedOpenAiClient(
              delegate.sync(),
              chatInstrumenter,
              embeddingInstrumenter,
              responsesInstrumenter,
              eventLogger,
              captureMessageContent)
          .createProxy();
    }
    return super.invoke(proxy, method, args);
  }
}
