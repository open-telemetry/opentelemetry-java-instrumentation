/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v1_9;

import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;
import static io.opentelemetry.instrumentation.testing.util.TestServerServiceMapping.expectedMappedServiceName;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PROTOCOL_VERSION;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.UrlAttributes.URL_FULL;
import static io.opentelemetry.semconv.incubating.ServerIncubatingAttributes.SERVER_SERVICE_NAME;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ning.http.client.AsyncCompletionHandler;
import com.ning.http.client.AsyncCompletionHandlerBase;
import com.ning.http.client.AsyncHttpClient;
import com.ning.http.client.AsyncHttpClientConfig;
import com.ning.http.client.Request;
import com.ning.http.client.RequestBuilder;
import com.ning.http.client.Response;
import com.ning.http.client.providers.jdk.JDKAsyncHttpProvider;
import com.ning.http.client.uri.Uri;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpClientTest;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientResult;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientTestOptions;
import io.opentelemetry.sdk.testing.assertj.SpanDataAssert;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class AsyncHttpClientTest extends AbstractHttpClientTest<Request> {

  @RegisterExtension
  static final InstrumentationExtension testing = HttpClientInstrumentationExtension.forAgent();

  private static final int CONNECTION_TIMEOUT_MS = (int) CONNECTION_TIMEOUT.toMillis();
  private static final int READ_TIMEOUT_MS = (int) READ_TIMEOUT.toMillis();

  private static final AsyncHttpClient client = buildClient(false);
  private static final AsyncHttpClient clientWithReadTimeout = buildClient(true);

  private static AsyncHttpClient buildClient(boolean readTimeout) {
    AsyncHttpClientConfig.Builder builder =
        new AsyncHttpClientConfig.Builder().setConnectTimeout(CONNECTION_TIMEOUT_MS);
    // Netty 3 does not complete TLS 1.3 handshakes on affected JDK versions.
    if (System.getProperty("java.vm.name").contains("OpenJ9")
        || Integer.parseInt(System.getProperty("java.specification.version").replace("1.", ""))
            >= 25) {
      builder.setEnabledProtocols(new String[] {"TLSv1.2"});
    }
    if (readTimeout) {
      builder.setReadTimeout(READ_TIMEOUT_MS);
    }
    return new AsyncHttpClient(builder.build());
  }

  @AfterAll
  static void tearDown() {
    client.close();
    clientWithReadTimeout.close();
  }

  private static AsyncHttpClient getClient(URI uri) {
    if (uri.getPath().endsWith("/read-timeout")) {
      return clientWithReadTimeout;
    }
    return client;
  }

  @Test
  void executorRejectsSubmission() {
    AsyncHttpClientConfig config = new AsyncHttpClientConfig.Builder().build();
    config.executorService().shutdown();
    Request request = new RequestBuilder("GET").setUrl("http://localhost/").build();

    try (AsyncHttpClient jdkClient =
        new AsyncHttpClient(new JDKAsyncHttpProvider(config), config)) {
      testing.runWithSpan(
          "parent",
          () -> {
            assertThatThrownBy(() -> jdkClient.executeRequest(request))
                .isExactlyInstanceOf(RejectedExecutionException.class);
            testing.runWithSpan("after", () -> {});
          });
    }

    assertSubmissionFailure(RejectedExecutionException.class.getName(), false);
  }

  @Test
  void onThrowableCompletesBeforeSubmissionThrows() {
    AsyncHttpClientConfig config = new AsyncHttpClientConfig.Builder().build();
    JDKAsyncHttpProvider provider = new JDKAsyncHttpProvider(config);
    provider.close();
    Request request = new RequestBuilder("GET").setUrl("http://localhost/").build();
    IllegalStateException failure = new IllegalStateException("Callback failed");

    try (AsyncHttpClient jdkClient = new AsyncHttpClient(provider, config)) {
      testing.runWithSpan(
          "parent",
          () -> {
            AsyncCompletionHandlerBase handler =
                new AsyncCompletionHandlerBase() {
                  @Override
                  public void onThrowable(Throwable throwable) {
                    assertThat(throwable)
                        .isExactlyInstanceOf(IOException.class)
                        .hasMessage("Closed");
                    testing.runWithSpan("callback", () -> {});
                    throw failure;
                  }
                };
            assertThatThrownBy(() -> jdkClient.executeRequest(request, handler)).isSameAs(failure);
            testing.runWithSpan("after", () -> {});
          });
    }

    assertSubmissionFailure(IOException.class.getName(), true);
  }

  private static void assertSubmissionFailure(String errorType, boolean hasCallbackSpan) {
    testing.waitAndAssertTraces(trace -> {
      List<Consumer<SpanDataAssert>> spans = new ArrayList<>();
      spans.add(span -> span.hasName("parent").hasNoParent());
      spans.add(span ->
          span.hasKind(SpanKind.CLIENT)
              .hasParent(trace.getSpan(0))
              .hasStatus(StatusData.error())
              .hasAttributesSatisfyingExactly(
                  equalTo(HTTP_REQUEST_METHOD, "GET"),
                  equalTo(SERVER_ADDRESS, "localhost"),
                  equalTo(SERVER_PORT, 80L),
                  equalTo(URL_FULL, "http://localhost/"),
                  equalTo(SERVER_SERVICE_NAME, expectedMappedServiceName()),
                  equalTo(ERROR_TYPE, errorType)));
      if (hasCallbackSpan) {
        spans.add(span -> span.hasName("callback").hasParent(trace.getSpan(0)));
      }
      spans.add(span -> span.hasName("after").hasParent(trace.getSpan(0)));
      trace.hasSpansSatisfyingExactly(spans);
    });
    testing.waitAndAssertMetrics(
        "io.opentelemetry.async-http-client-1.9",
        "http.client.request.duration",
        metrics ->
            metrics
                .singleElement()
                .satisfies(metric ->
                    assertThat(metric)
                        .hasHistogramPointsSatisfying(point ->
                            point
                                .hasCount(1)
                                .hasAttributesSatisfyingExactly(
                                    equalTo(HTTP_REQUEST_METHOD, "GET"),
                                    equalTo(SERVER_ADDRESS, "localhost"),
                                    equalTo(SERVER_PORT, 80L),
                                    equalTo(ERROR_TYPE, errorType)))));
  }

  @Override
  public Request buildRequest(String method, URI uri, Map<String, String> headers) {
    RequestBuilder requestBuilder = new RequestBuilder(method).setUri(Uri.create(uri.toString()));
    for (Map.Entry<String, String> entry : headers.entrySet()) {
      requestBuilder.setHeader(entry.getKey(), entry.getValue());
    }
    return requestBuilder.build();
  }

  @Override
  public int sendRequest(Request request, String method, URI uri, Map<String, String> headers)
      throws ExecutionException, InterruptedException {
    return getClient(uri).executeRequest(request).get().getStatusCode();
  }

  @Override
  public void sendRequestWithCallback(
      Request request,
      String method,
      URI uri,
      Map<String, String> headers,
      HttpClientResult requestResult) {
    getClient(uri)
        .executeRequest(
            request,
            new AsyncCompletionHandler<Void>() {
              @Override
              public Void onCompleted(Response response) {
                requestResult.complete(response.getStatusCode());
                return null;
              }

              @Override
              public void onThrowable(Throwable throwable) {
                requestResult.complete(throwable);
              }
            });
  }

  @Override
  protected void configure(HttpClientTestOptions.Builder optionsBuilder) {
    optionsBuilder.spanEndsAfterBody();
    optionsBuilder.disableTestRedirects();

    // disable read timeout test for non latest because it is flaky with 1.9.0
    if (!testLatestDeps()) {
      optionsBuilder.disableTestReadTimeout();
    }

    optionsBuilder.setHttpAttributes(endpoint -> {
      Set<AttributeKey<?>> attributes =
          new HashSet<>(HttpClientTestOptions.DEFAULT_HTTP_ATTRIBUTES);
      attributes.remove(NETWORK_PROTOCOL_VERSION);
      return attributes;
    });
  }
}
