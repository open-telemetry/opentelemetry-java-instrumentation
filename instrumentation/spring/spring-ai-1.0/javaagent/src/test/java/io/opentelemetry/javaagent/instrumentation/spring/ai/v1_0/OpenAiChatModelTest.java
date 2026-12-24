/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0;

import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_REQUEST_TOP_K;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.beans.NotWritablePropertyException;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

class OpenAiChatModelTest extends AbstractOpenAiChatModelTest {

  @RegisterExtension
  static final InstrumentationExtension testing =
      AgentInstrumentationExtension.builder()
          .allowAdditionalSpanScopes("io.opentelemetry.http-url-connection")
          .build();

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  @SuppressWarnings("deprecation") // using deprecated semconv
  void rejectsUnsupportedTopKWithoutRecordingIt(boolean streaming) {
    ChatModel chatModel = openAiChatModel(openAi.baseUrl(), "gpt-4o-mini");
    Prompt prompt = new Prompt("hello", ChatOptions.builder().topK(40).build());

    RuntimeException failure =
        catchThrowableOfType(
            RuntimeException.class,
            () -> {
              if (streaming) {
                chatModel.stream(prompt).blockLast();
              } else {
                chatModel.call(prompt);
              }
            });
    assertThat(failure)
        .hasMessageContaining("Failed to convert")
        .hasRootCauseInstanceOf(NotWritablePropertyException.class);
    assertThat(openAi.getAllServeEvents()).isEmpty();
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("chat gpt-4o-mini")
                .hasStatus(StatusData.error())
                .hasException(failure)
                .hasAttributesSatisfying(
                    attributes -> assertThat(attributes.get(GEN_AI_REQUEST_TOP_K)).isNull())));
  }

  @Override
  protected InstrumentationExtension testing() {
    return testing;
  }

  @Override
  protected ChatModel openAiChatModel(String baseUrl, String model) {
    OpenAiApi openAiApi =
        OpenAiApi.builder()
            .baseUrl(baseUrl)
            .apiKey("unused")
            .completionsPath("/chat/completions")
            .restClientBuilder(
                RestClient.builder().requestFactory(new SimpleClientHttpRequestFactory()))
            .build();
    return OpenAiChatModel.builder()
        .openAiApi(openAiApi)
        .defaultOptions(OpenAiChatOptions.builder().model(model).build())
        .build();
  }
}
