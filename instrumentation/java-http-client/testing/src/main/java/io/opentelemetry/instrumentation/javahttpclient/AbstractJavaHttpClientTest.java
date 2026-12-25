/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.javahttpclient;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.instrumentation.testing.util.TelemetryDataUtil.orderByRootSpanName;
import static io.opentelemetry.instrumentation.testing.util.TestServerServiceMapping.expectedMappedServiceName;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.UrlAttributes.URL_FULL;
import static io.opentelemetry.semconv.incubating.ServerIncubatingAttributes.SERVER_SERVICE_NAME;
import static java.util.Collections.emptyMap;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpClientTest;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientResult;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientTestOptions;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

public abstract class AbstractJavaHttpClientTest extends AbstractHttpClientTest<HttpRequest> {

  private HttpClient client;

  @BeforeAll
  void setUp() {
    HttpClient.Builder httpClientBuilder =
        HttpClient.newBuilder()
            .connectTimeout(CONNECTION_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NORMAL);
    configureHttpClientBuilder(httpClientBuilder);
    HttpClient httpClient = httpClientBuilder.build();
    client = configureHttpClient(httpClient);
  }

  protected abstract void configureHttpClientBuilder(HttpClient.Builder httpClientBuilder);

  protected abstract HttpClient configureHttpClient(HttpClient httpClient);

  @Override
  public HttpRequest buildRequest(String method, URI uri, Map<String, String> headers) {
    HttpRequest.Builder requestBuilder =
        HttpRequest.newBuilder().uri(uri).method(method, HttpRequest.BodyPublishers.noBody());
    headers.forEach(requestBuilder::header);
    if (client.version() == HttpClient.Version.HTTP_2) {
      // notify HttpClientTestServer that the request comes from java http client using http/2 so
      // that the server can work around http/2 tests failing with java.io.IOException: RST_STREAM
      // received
      requestBuilder.header("java-http-client-http2", "true");
    }
    if (uri.getPath().endsWith("/read-timeout")) {
      requestBuilder.timeout(READ_TIMEOUT);
    }
    return requestBuilder.build();
  }

  @Override
  public int sendRequest(HttpRequest request, String method, URI uri, Map<String, String> headers)
      throws IOException, InterruptedException {
    return client.send(request, HttpResponse.BodyHandlers.ofString()).statusCode();
  }

  @Override
  public void sendRequestWithCallback(
      HttpRequest request,
      String method,
      URI uri,
      Map<String, String> headers,
      HttpClientResult httpClientResult) {
    client
        .sendAsync(request, HttpResponse.BodyHandlers.ofString())
        .whenComplete((response, throwable) -> {
          if (throwable == null) {
            httpClientResult.complete(response.statusCode());
          } else if (throwable.getCause() != null) {
            httpClientResult.complete(throwable.getCause());
          } else {
            httpClientResult.complete(
                new IllegalStateException("throwable.getCause() returned null", throwable));
          }
        });
  }

  @Override
  protected void configure(HttpClientTestOptions.Builder optionsBuilder) {
    optionsBuilder.setMaxRedirects(5);
    optionsBuilder.spanEndsAfterBody();
  }

  @SuppressWarnings("Interruption") // test calls CompletableFuture.cancel with true
  @Test
  void cancelRequest() throws InterruptedException {
    boolean isJdk11 = "11".equals(System.getProperty("java.specification.version"));
    String method = "GET";
    URI uri = resolveAddress("/long-request");

    CompletableFuture<String> future =
        testing.runWithSpan(
            "parent",
            () -> {
              HttpRequest request =
                  HttpRequest.newBuilder()
                      .uri(uri)
                      .method(method, HttpRequest.BodyPublishers.noBody())
                      .header("delay", String.valueOf(SECONDS.toMillis(5)))
                      .build();
              return client
                  .sendAsync(request, HttpResponse.BodyHandlers.ofString())
                  .thenApply(HttpResponse::body)
                  .whenComplete((response, throwable) ->
                      testing.runWithSpan(
                          "child",
                          () -> {
                            if (throwable != null && throwable.getCause() != null) {
                              Span.current()
                                  .setAttribute(
                                      "throwable", throwable.getCause().getClass().getName());
                            }
                          }))
                  // this stage is only added to trigger the whenComplete stage when this stage gets
                  // cancelled
                  .exceptionally(ex -> "cancelled");
            });

    // sleep a bit to let the request start
    Thread.sleep(1_000);
    future.cancel(true);
    assertThatThrownBy(future::get).isInstanceOf(CancellationException.class);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasNoParent(),
            span ->
                span.hasName("GET")
                    .hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasStatus(StatusData.error())
                    .hasAttributesSatisfyingExactly(
                        equalTo(URL_FULL, uri.toString()),
                        equalTo(SERVER_ADDRESS, uri.getHost()),
                        equalTo(SERVER_PORT, uri.getPort()),
                        equalTo(HTTP_REQUEST_METHOD, method),
                        equalTo(ERROR_TYPE, CancellationException.class.getName()),
                        equalTo(SERVER_SERVICE_NAME, expectedMappedServiceName())),
            span ->
                span.hasName("test-http-server")
                    .hasKind(SpanKind.SERVER)
                    .hasParent(trace.getSpan(1))
                    // jdk 11 does not cancel the request on the server side so the request
                    // succeeds
                    .hasStatus(isJdk11 ? StatusData.unset() : StatusData.error()),
            span ->
                span.hasName("child")
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(
                        equalTo(stringKey("throwable"), CancellationException.class.getName()))));
  }

  @Test
  void requestWithMixedCaseExistingTracingHeaders() throws IOException, InterruptedException {
    String method = "GET";
    URI uri = resolveAddress("/success");
    Map<String, String> headers =
        Map.of("Traceparent", "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01");

    HttpRequest request = buildRequest(method, uri, headers);
    int responseCode = sendRequest(request, method, uri, headers);

    assertThat(responseCode).isEqualTo(200);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> assertClientSpan(span, uri, method, responseCode, null).hasNoParent(),
            span -> assertServerSpan(span).hasParent(trace.getSpan(0))));
  }

  @Test
  void shouldSuppressNestedClientSpanInSendAsync() throws Throwable {
    URI uri = resolveAddress("/success");
    HttpClientResult result =
        testing.runWithHttpClientSpan(
            "parent-client-span",
            () -> {
              HttpClientResult httpClientResult = new HttpClientResult(() -> {});
              sendRequestWithCallback(
                  buildRequest("GET", uri, emptyMap()), "GET", uri, emptyMap(), httpClientResult);
              return httpClientResult;
            });

    assertThat(result.get()).isEqualTo(200);

    assertThat(sendRequest(buildRequest("GET", uri, emptyMap()), "GET", uri, emptyMap()))
        .isEqualTo(200);

    testing.waitAndAssertSortedTraces(
        orderByRootSpanName("parent-client-span", "test-http-server", "GET"),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("parent-client-span").hasKind(SpanKind.CLIENT).hasNoParent()),
        trace -> trace.hasSpansSatisfyingExactly(span -> assertServerSpan(span)),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasKind(SpanKind.CLIENT).hasNoParent(),
                span -> assertServerSpan(span).hasParent(trace.getSpan(0))));
  }
}
