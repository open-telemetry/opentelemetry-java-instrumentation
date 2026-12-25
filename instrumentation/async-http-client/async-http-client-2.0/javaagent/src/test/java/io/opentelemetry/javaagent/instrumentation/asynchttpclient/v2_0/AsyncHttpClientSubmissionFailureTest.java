/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0;

import static io.opentelemetry.instrumentation.testing.util.TestServerServiceMapping.expectedMappedServiceName;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.UrlAttributes.URL_FULL;
import static io.opentelemetry.semconv.incubating.ServerIncubatingAttributes.SERVER_SERVICE_NAME;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.util.concurrent.RejectedExecutionException;
import org.asynchttpclient.AsyncCompletionHandlerBase;
import org.asynchttpclient.AsyncHandler;
import org.asynchttpclient.DefaultAsyncHttpClient;
import org.asynchttpclient.ListenableFuture;
import org.asynchttpclient.Request;
import org.asynchttpclient.RequestBuilder;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AsyncHttpClientSubmissionFailureTest {
  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void submissionFailure(boolean callHandler) {
    RejectedExecutionException submissionFailure = new RejectedExecutionException("rejected");
    IllegalStateException callbackFailure = new IllegalStateException("callback failure");
    String expectedErrorType =
        (callHandler ? callbackFailure : submissionFailure).getClass().getName();
    Request request = new RequestBuilder("GET").setUrl("http://localhost:12345/").build();
    AsyncCompletionHandlerBase handler = new AsyncCompletionHandlerBase();
    try (RejectingClient client =
        new RejectingClient(submissionFailure, callbackFailure, callHandler)) {
      testing.runWithSpan(
          "parent",
          () -> {
            ContextKey<String> key = ContextKey.named("caller-value");
            try (Scope ignored = Context.current().with(key, "caller").makeCurrent()) {
              assertThatThrownBy(() -> client.executeRequest(request, handler))
                  .isSameAs(submissionFailure);
              assertThat(Context.current().get(key)).isEqualTo("caller");
              testing.runWithSpan("after", () -> {});
            }
          });
    }

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasNoParent(),
            span ->
                span.hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasStatus(StatusData.error())
                    .hasAttributesSatisfyingExactly(
                        equalTo(HTTP_REQUEST_METHOD, "GET"),
                        equalTo(URL_FULL, "http://localhost:12345/"),
                        equalTo(SERVER_ADDRESS, "localhost"),
                        equalTo(SERVER_PORT, 12345),
                        equalTo(SERVER_SERVICE_NAME, expectedMappedServiceName()),
                        equalTo(ERROR_TYPE, expectedErrorType)),
            span -> span.hasName("after").hasParent(trace.getSpan(0))));
    testing.waitAndAssertMetrics(
        "io.opentelemetry.async-http-client-2.0",
        metric ->
            metric
                .hasName("http.client.request.duration")
                .hasHistogramPointsSatisfying(point ->
                    point
                        .hasCount(1)
                        .hasAttributesSatisfyingExactly(
                            equalTo(HTTP_REQUEST_METHOD, "GET"),
                            equalTo(SERVER_ADDRESS, "localhost"),
                            equalTo(SERVER_PORT, 12345),
                            equalTo(ERROR_TYPE, expectedErrorType))));
  }

  private static class RejectingClient extends DefaultAsyncHttpClient {
    private final RejectedExecutionException submissionFailure;
    private final IllegalStateException callbackFailure;
    private final boolean callHandler;

    private RejectingClient(
        RejectedExecutionException submissionFailure,
        IllegalStateException callbackFailure,
        boolean callHandler) {
      this.submissionFailure = submissionFailure;
      this.callbackFailure = callbackFailure;
      this.callHandler = callHandler;
    }

    @Override
    public <T> ListenableFuture<T> executeRequest(Request request, AsyncHandler<T> handler) {
      if (callHandler) {
        handler.onThrowable(callbackFailure);
      }
      throw submissionFailure;
    }
  }
}
