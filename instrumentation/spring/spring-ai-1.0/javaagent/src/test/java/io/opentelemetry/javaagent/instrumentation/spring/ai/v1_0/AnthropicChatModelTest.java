/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0;

import javax.annotation.Nullable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.anthropic.api.AnthropicApi;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.client.reactive.JdkClientHttpConnector;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

class AnthropicChatModelTest extends AbstractAnthropicChatModelTest {

  @ParameterizedTest
  @CsvSource({"false, 20, , 20", "false, 20, 40, 40", "false, , ,", "true, 20, 40, 40"})
  void recordsTopKSentToAnthropic(
      boolean streaming,
      @Nullable Integer defaultTopK,
      @Nullable Integer promptTopK,
      @Nullable Integer expectedTopK) {
    AnthropicApi api =
        AnthropicApi.builder()
            .baseUrl(anthropic.baseUrl())
            .apiKey("unused")
            .restClientBuilder(
                RestClient.builder().requestFactory(new SimpleClientHttpRequestFactory()))
            .webClientBuilder(WebClient.builder().clientConnector(new JdkClientHttpConnector()))
            .build();
    AnthropicChatModel chatModel =
        AnthropicChatModel.builder()
            .anthropicApi(api)
            .defaultOptions(
                AnthropicChatOptions.builder().model(MODEL).maxTokens(16).topK(defaultTopK).build())
            .build();
    Prompt prompt =
        promptTopK == null
            ? new Prompt("hello")
            : new Prompt("hello", ChatOptions.builder().topK(promptTopK).build());

    assertRequestTopK(chatModel, prompt, streaming, expectedTopK, !streaming);
  }
}
