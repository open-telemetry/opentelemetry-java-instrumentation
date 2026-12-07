/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0;

import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static java.util.Collections.emptyMap;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientResult;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientTestOptions;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.net.URI;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import org.asynchttpclient.AsyncCompletionHandler;
import org.asynchttpclient.HttpResponseStatus;
import org.asynchttpclient.ListenableFuture;
import org.asynchttpclient.Request;
import org.asynchttpclient.Response;
import org.junit.jupiter.api.Test;

class AsyncHttpClientCompletableFutureTest extends AsyncHttpClientTest {

  @Test
  void cancelledCompletionFutureEndsSpan() throws Exception {
    assumeTrue(testLatestDeps());

    URI uri = resolveAddress("/success");
    CountDownLatch statusReceived = new CountDownLatch(1);
    CountDownLatch releaseResponse = new CountDownLatch(1);
    ListenableFuture<Response> request =
        getClient(uri)
            .executeRequest(
                buildRequest("GET", uri, emptyMap()),
                new AsyncCompletionHandler<Response>() {
                  @Override
                  public State onStatusReceived(HttpResponseStatus status) throws Exception {
                    statusReceived.countDown();
                    if (!releaseResponse.await(10, SECONDS)) {
                      throw new IllegalStateException("Timed out waiting to release response");
                    }
                    return super.onStatusReceived(status);
                  }

                  @Override
                  public Response onCompleted(Response response) {
                    return response;
                  }
                });
    CompletableFuture<Response> future = request.toCompletableFuture();
    try {
      assertThat(statusReceived.await(10, SECONDS)).isTrue();
      assertThat(future.cancel(true)).isTrue();
      assertThat(request.isCancelled()).isFalse();
    } finally {
      releaseResponse.countDown();
    }

    testing.waitAndAssertTraces(trace -> {
      trace.hasSpansSatisfyingExactly(
          span ->
              span.hasName("GET")
                  .hasKind(SpanKind.CLIENT)
                  .hasStatus(StatusData.error())
                  .hasAttributesSatisfying(attributes ->
                      assertThat(attributes)
                          .containsEntry(ERROR_TYPE, CancellationException.class.getName())),
          span -> assertServerSpan(span).hasParent(trace.getSpan(0)));
      assertThat(trace.getSpan(0).getInstrumentationScopeInfo().getName())
          .isEqualTo("io.opentelemetry.async-http-client-2.0");
    });
    assertThat(request.isCancelled()).isFalse();
  }

  @Override
  protected void configure(HttpClientTestOptions.Builder optionsBuilder) {
    super.configure(optionsBuilder);

    optionsBuilder.setHasSendRequest(false);
    optionsBuilder.disableTestRedirects();
  }

  @Override
  public int sendRequest(Request request, String method, URI uri, Map<String, String> headers) {
    throw new IllegalStateException("this test only tests requests with CompletableFuture");
  }

  @Override
  public void sendRequestWithCallback(
      Request request,
      String method,
      URI uri,
      Map<String, String> headers,
      HttpClientResult requestResult) {
    getClient(uri)
        .executeRequest(request)
        .toCompletableFuture()
        .whenComplete((response, throwable) -> {
          if (throwable == null) {
            requestResult.complete(response.getStatusCode());
          } else {
            requestResult.complete(throwable);
          }
        });
  }
}
