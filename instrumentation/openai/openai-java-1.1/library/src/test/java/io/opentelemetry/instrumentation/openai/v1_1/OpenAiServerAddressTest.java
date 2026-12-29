/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import static org.assertj.core.api.Assertions.assertThat;

import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class OpenAiServerAddressTest {

  @RegisterExtension
  private static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  @ParameterizedTest
  @CsvSource({
    "http://localhost:8080/v1, localhost, 8080",
    "https://example.com/v1, example.com, 443",
    "http://example.com/v1, example.com, 80",
    "https://example-resource.openai.azure.com/openai/v1, example-resource.openai.azure.com, 443",
    "http://openai_service:8080/v1, openai_service, 8080",
    "http://[::1]:8080/v1, ::1, 8080",
    "https://[::1]/v1, ::1, 443",
    "https://user:secret@example.com/v1, example.com, 443",
    "http://user:secret@example.com:8080/v1, example.com, 8080",
  })
  void parsesBaseUrl(String baseUrl, String address, int port) {
    OpenAiServerAddress serverAddress = OpenAiServerAddress.parse(baseUrl);

    assertThat(serverAddress.getAddress()).isEqualTo(address);
    assertThat(serverAddress.getPort()).isEqualTo(port);
  }

  @Test
  void omitsPortForUnknownScheme() {
    OpenAiServerAddress serverAddress = OpenAiServerAddress.parse("ftp://example.com/v1");

    assertThat(serverAddress.getAddress()).isEqualTo("example.com");
    assertThat(serverAddress.getPort()).isNull();
  }

  @ParameterizedTest
  @ValueSource(strings = {"not a url", "localhost:8080", "http:///v1", "http://[::1/v1"})
  void ignoresBaseUrlWithoutHost(String baseUrl) {
    assertThat(OpenAiServerAddress.parse(baseUrl)).isSameAs(OpenAiServerAddress.EMPTY);
  }

  @Test
  void readsClientBaseUrl() {
    OpenAIClient client =
        OpenAIOkHttpClient.builder()
            .baseUrl("https://example.com:8443/v1")
            .apiKey("unused")
            .build();
    cleanup.deferCleanup(client::close);

    OpenAiServerAddress serverAddress = OpenAiServerAddress.create(client);

    assertThat(serverAddress.getAddress()).isEqualTo("example.com");
    assertThat(serverAddress.getPort()).isEqualTo(8443);
  }

  @Test
  void readsClientDefaultBaseUrl() {
    OpenAIClient client = OpenAIOkHttpClient.builder().apiKey("unused").build();
    cleanup.deferCleanup(client::close);

    OpenAiServerAddress serverAddress = OpenAiServerAddress.create(client);

    assertThat(serverAddress.getAddress()).isEqualTo("api.openai.com");
    assertThat(serverAddress.getPort()).isEqualTo(443);
  }

  @Test
  void ignoresObjectWithoutClientOptions() {
    assertThat(OpenAiServerAddress.create(new Object())).isSameAs(OpenAiServerAddress.EMPTY);
  }
}
