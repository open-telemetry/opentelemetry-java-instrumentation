/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0;

import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.prompt.Prompt;

class AnthropicChatModelV2Test extends AbstractAnthropicChatModelTest {

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  @SuppressWarnings("removal") // exercising the deprecated topK option
  void recordsTopKOnlyWhenSentToAnthropic(boolean streaming) {
    int configuredTopK = 40;
    AnthropicChatModel model =
        AnthropicChatModel.builder()
            .options(
                AnthropicChatOptions.builder()
                    .baseUrl(anthropic.baseUrl())
                    .apiKey("unused")
                    .model(MODEL)
                    .maxTokens(16)
                    .topK(configuredTopK)
                    .build())
            .build();

    // Spring AI 2.1.1 ignores topK even when explicitly configured.
    assertRequestTopK(
        model, new Prompt("hello"), streaming, testLatestDeps() ? null : configuredTopK, true);
  }
}
