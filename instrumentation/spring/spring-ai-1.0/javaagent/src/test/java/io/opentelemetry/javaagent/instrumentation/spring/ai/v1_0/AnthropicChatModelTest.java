/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.jsonResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_REQUEST_TOP_K;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.anthropic.api.AnthropicApi;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

class AnthropicChatModelTest {

  private static final String MODEL = "claude-sonnet-4-5";
  private static final int DEFAULT_TOP_K = 20;

  @RegisterExtension
  static final InstrumentationExtension testing =
      AgentInstrumentationExtension.builder()
          .allowAdditionalSpanScopes("io.opentelemetry.http-url-connection")
          .build();

  @RegisterExtension
  static final WireMockExtension anthropic =
      WireMockExtension.newInstance().options(options().dynamicPort()).build();

  @ParameterizedTest
  @NullSource
  @ValueSource(ints = 40)
  @SuppressWarnings("deprecation") // using deprecated semconv
  void recordsTopKSentToAnthropic(Integer promptTopK) {
    int expectedTopK = promptTopK == null ? DEFAULT_TOP_K : promptTopK;
    anthropic.stubFor(
        post("/v1/messages")
            .withRequestBody(matchingJsonPath("$.top_k", equalTo(Integer.toString(expectedTopK))))
            .willReturn(
                jsonResponse(
                    """
                    {
                      "id": "msg_test",
                      "type": "message",
                      "role": "assistant",
                      "content": [{"type": "text", "text": "hello"}],
                      "model": "claude-sonnet-4-5",
                      "stop_reason": "end_turn",
                      "usage": {"input_tokens": 2, "output_tokens": 1}
                    }
                    """,
                    200)));
    AnthropicApi api =
        AnthropicApi.builder()
            .baseUrl(anthropic.baseUrl())
            .apiKey("unused")
            .restClientBuilder(
                RestClient.builder().requestFactory(new SimpleClientHttpRequestFactory()))
            .build();
    AnthropicChatModel chatModel =
        AnthropicChatModel.builder()
            .anthropicApi(api)
            .defaultOptions(
                AnthropicChatOptions.builder()
                    .model(MODEL)
                    .maxTokens(16)
                    .topK(DEFAULT_TOP_K)
                    .build())
            .build();
    Prompt prompt =
        promptTopK == null
            ? new Prompt("hello")
            : new Prompt("hello", ChatOptions.builder().topK(promptTopK).build());

    ChatResponse response = chatModel.call(prompt);

    assertThat(response.getResult().getOutput().getText()).isEqualTo("hello");
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span ->
                span.hasName("chat " + MODEL)
                    .hasAttribute(GEN_AI_REQUEST_TOP_K, (double) expectedTopK),
            span -> span.hasName("POST").hasParent(trace.getSpan(0))));
  }
}
