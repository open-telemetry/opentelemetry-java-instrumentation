/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.javahttpclient;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.instrumentation.javahttpclient.AbstractJavaHttpClientTest;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientTestOptions;
import io.opentelemetry.javaagent.testing.common.TestAgentListenerAccess;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class JavaHttpClientTest {

  abstract static class AbstractTest extends AbstractJavaHttpClientTest {
    @RegisterExtension
    static final InstrumentationExtension testing = HttpClientInstrumentationExtension.forAgent();

    @Override
    protected HttpClient configureHttpClient(HttpClient httpClient) {
      return httpClient;
    }
  }

  @Nested
  class Http1ClientTest extends AbstractTest {

    @Override
    protected void configureHttpClientBuilder(HttpClient.Builder httpClientBuilder) {
      httpClientBuilder.version(HttpClient.Version.HTTP_1_1);
    }

    @Test
    void tracesRequestAfterSendAsyncRejectsNullRequest() throws Exception {
      HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
      assertThatThrownBy(() -> client.sendAsync(null, BodyHandlers.discarding()))
          .isInstanceOf(NullPointerException.class);

      assertTracedRequest(client);
    }

    @Test
    void tracesRequestAfterSendAsyncSpanSetupFails() throws Exception {
      HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
      HttpRequest failingRequest = mock(HttpRequest.class);
      IllegalStateException failure = new IllegalStateException("request method unavailable");
      when(failingRequest.method()).thenThrow(failure);

      // Call the three-argument overload directly so only one advice invocation sees the failure.
      assertThatThrownBy(() -> client.sendAsync(failingRequest, BodyHandlers.discarding(), null))
          .isSameAs(failure);
      assertThat(TestAgentListenerAccess.getAndResetAdviceFailureCount()).isEqualTo(1);

      assertTracedRequest(client);
    }

    private void assertTracedRequest(HttpClient client) throws Exception {
      URI uri = resolveAddress("/success");
      HttpRequest request = HttpRequest.newBuilder(uri).build();
      assertThat(client.sendAsync(request, BodyHandlers.discarding()).get(10, SECONDS).statusCode())
          .isEqualTo(200);

      testing.waitAndAssertTraces(trace ->
          trace.hasSpansSatisfyingExactly(
              span -> assertClientSpan(span, uri, "GET", 200, null).hasNoParent(),
              span -> assertServerSpan(span).hasParent(trace.getSpan(0))));
    }
  }

  @Nested
  class Http2ClientTest extends AbstractTest {

    @Override
    protected void configureHttpClientBuilder(HttpClient.Builder httpClientBuilder) {
      httpClientBuilder.version(HttpClient.Version.HTTP_2);
    }

    @Override
    protected void configure(HttpClientTestOptions.Builder optionsBuilder) {
      super.configure(optionsBuilder);

      optionsBuilder.setHttpProtocolVersion(uri -> {
        String uriString = uri.toString();
        if (uriString.equals("http://localhost:61/") || uriString.equals("https://192.0.2.1/")) {
          return "1.1";
        }
        return "2";
      });
    }
  }
}
