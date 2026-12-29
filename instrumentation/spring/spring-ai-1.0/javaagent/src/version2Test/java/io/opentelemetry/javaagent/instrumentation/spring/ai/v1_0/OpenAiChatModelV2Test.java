/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0;

import com.openai.client.OpenAIClientImpl;
import com.openai.core.ClientOptions;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.http.okhttp.SpringAiOpenAiHttpClient;

class OpenAiChatModelV2Test extends AbstractOpenAiChatModelTest {

  @RegisterExtension
  static final InstrumentationExtension testing =
      AgentInstrumentationExtension.builder()
          .allowAdditionalSpanScopes("io.opentelemetry.okhttp-3.0")
          .build();

  private static SpringAiOpenAiHttpClient httpClient;

  @BeforeAll
  static void setUp() {
    httpClient = SpringAiOpenAiHttpClient.builder().build();
  }

  @AfterAll
  static void tearDown() {
    httpClient.close();
  }

  @Override
  protected InstrumentationExtension testing() {
    return testing;
  }

  @Override
  protected ChatModel openAiChatModel(String baseUrl, String model) {
    OpenAIClientImpl openAiClient =
        new OpenAIClientImpl(
            ClientOptions.builder()
                .baseUrl(baseUrl)
                .apiKey("unused")
                .httpClient(httpClient)
                .build());
    return OpenAiChatModel.builder()
        .openAiClient(openAiClient)
        .openAiClientAsync(openAiClient.async())
        .options(OpenAiChatOptions.builder().model(model).build())
        .build();
  }
}
