/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import com.openai.models.chat.completions.ChatCompletion;
import com.openai.services.async.ChatServiceAsync;
import io.opentelemetry.api.logs.Logger;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import java.lang.reflect.Method;

final class InstrumentedChatServiceAsync extends DelegatingInvocationHandler<ChatServiceAsync> {

  private final Instrumenter<ChatCompletionRequest, ChatCompletion> instrumenter;
  private final Logger eventLogger;
  private final boolean captureMessageContent;
  private final OpenAiServerAddress serverAddress;

  InstrumentedChatServiceAsync(
      ChatServiceAsync delegate,
      Instrumenter<ChatCompletionRequest, ChatCompletion> instrumenter,
      Logger eventLogger,
      boolean captureMessageContent,
      OpenAiServerAddress serverAddress) {
    super(delegate);
    this.instrumenter = instrumenter;
    this.eventLogger = eventLogger;
    this.captureMessageContent = captureMessageContent;
    this.serverAddress = serverAddress;
  }

  @Override
  protected Class<ChatServiceAsync> getProxyType() {
    return ChatServiceAsync.class;
  }

  @Override
  protected ChatServiceAsync wrap(ChatServiceAsync delegate) {
    return new InstrumentedChatServiceAsync(
            delegate,
            instrumenter,
            eventLogger,
            captureMessageContent,
            OpenAiServerAddress.create(delegate))
        .createProxy();
  }

  @Override
  public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
    String methodName = method.getName();
    Class<?>[] parameterTypes = method.getParameterTypes();
    if (methodName.equals("completions") && parameterTypes.length == 0) {
      return new InstrumentedChatCompletionServiceAsync(
              delegate.completions(),
              instrumenter,
              eventLogger,
              captureMessageContent,
              serverAddress)
          .createProxy();
    }
    return super.invoke(proxy, method, args);
  }
}
