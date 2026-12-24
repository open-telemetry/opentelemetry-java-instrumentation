/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.jsonResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_REQUEST_TOP_K;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.SpanDataAssert;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;

@SuppressWarnings("deprecation") // using deprecated semconv
abstract class AbstractAnthropicChatModelTest {
  static final String MODEL = "claude-sonnet-4-5";
  private static final String PATH = "/v1/messages";
  private static final String RESPONSE =
      """
      {
        "id": "msg_test",
        "type": "message",
        "role": "assistant",
        "content": [{"type": "text", "text": "hello"}],
        "model": "claude-sonnet-4-5",
        "stop_reason": "end_turn",
        "stop_sequence": null,
        "usage": {"input_tokens": 2, "output_tokens": 1}
      }
      """;
  private static final String STREAM_RESPONSE =
      """
      event: message_start
      data: {"type":"message_start","message":{"id":"msg_test","type":"message","role":"assistant","content":[],"model":"claude-sonnet-4-5","stop_reason":null,"stop_sequence":null,"usage":{"input_tokens":2,"output_tokens":0}}}

      event: content_block_start
      data: {"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}

      event: content_block_delta
      data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"hello"}}

      event: content_block_stop
      data: {"type":"content_block_stop","index":0}

      event: message_delta
      data: {"type":"message_delta","delta":{"stop_reason":"end_turn","stop_sequence":null},"usage":{"output_tokens":1}}

      event: message_stop
      data: {"type":"message_stop"}

      """;

  @RegisterExtension
  static final InstrumentationExtension testing =
      AgentInstrumentationExtension.builder()
          .allowAdditionalSpanScopes(
              "io.opentelemetry.http-url-connection", "io.opentelemetry.okhttp-3.0")
          .build();

  @RegisterExtension
  static final WireMockExtension anthropic =
      WireMockExtension.newInstance().options(options().dynamicPort()).build();

  static void assertRequestTopK(
      ChatModel model,
      Prompt prompt,
      boolean streaming,
      @Nullable Integer expectedTopK,
      boolean expectHttpSpan) {
    anthropic.stubFor(
        post(PATH)
            .willReturn(
                streaming
                    ? aResponse()
                        .withHeader("Content-Type", "text/event-stream")
                        .withBody(STREAM_RESPONSE)
                    : jsonResponse(RESPONSE, 200)));

    List<ChatResponse> responses =
        testing.runWithSpan(
            "parent",
            () ->
                streaming
                    ? model.stream(prompt).collectList().block(Duration.ofSeconds(10))
                    : List.of(model.call(prompt)));
    assertThat(responses)
        .flatExtracting(ChatResponse::getResults)
        .extracting(generation -> generation.getOutput().getText())
        .contains("hello");
    List<LoggedRequest> requests = anthropic.findAll(postRequestedFor(urlEqualTo(PATH)));
    assertThat(requests).hasSize(1);
    if (expectedTopK == null) {
      assertThat(requests.get(0).getBodyAsString()).doesNotContain("\"top_k\"");
    } else {
      anthropic.verify(
          1,
          postRequestedFor(urlEqualTo(PATH))
              .withRequestBody(matchingJsonPath("$.top_k", equalTo(expectedTopK.toString()))));
    }

    testing.waitAndAssertTraces(trace -> {
      List<Consumer<SpanDataAssert>> assertions = new ArrayList<>();
      assertions.add(span ->
          span.hasName("parent")
              .hasAttributesSatisfying(
                  attributes -> assertThat(attributes.get(GEN_AI_REQUEST_TOP_K)).isNull()));
      assertions.add(span ->
          span.hasName("chat " + MODEL)
              .hasParent(trace.getSpan(0))
              .hasAttributesSatisfying(attributes ->
                  assertThat(attributes.get(GEN_AI_REQUEST_TOP_K))
                      .isEqualTo(expectedTopK == null ? null : expectedTopK.doubleValue())));
      if (expectHttpSpan) {
        assertions.add(span ->
            span.hasName("POST")
                .hasParent(trace.getSpan(1))
                .hasAttributesSatisfying(
                    attributes -> assertThat(attributes.get(GEN_AI_REQUEST_TOP_K)).isNull()));
      }
      trace.hasSpansSatisfyingExactly(assertions);
    });
  }
}
