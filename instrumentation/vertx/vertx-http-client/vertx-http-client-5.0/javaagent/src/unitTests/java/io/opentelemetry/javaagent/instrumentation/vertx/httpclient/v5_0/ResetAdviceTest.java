/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.httpclient.v5_0;

import static io.opentelemetry.semconv.ExceptionAttributes.EXCEPTION_STACKTRACE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.javaagent.instrumentation.vertx.httpclient.common.v3_0.Contexts;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import io.vertx.core.Future;
import io.vertx.core.Promise;
import io.vertx.core.http.HttpClientRequest;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.StreamResetException;
import javax.annotation.Nullable;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ResetAdviceTest {

  @Test
  void acceptedResetRetainsCause() {
    HttpClientRequest request = mock(HttpClientRequest.class);
    Contexts contexts = mock(Contexts.class);
    VertxClientSingletons.CONTEXTS.set(request, contexts);
    Throwable cause = new IllegalStateException("distinctive reset cause");

    HttpRequestInstrumentation.ResetAdvice.onExit(request, 8, cause, Future.succeededFuture());

    ArgumentCaptor<Throwable> error = ArgumentCaptor.forClass(Throwable.class);
    verify(contexts)
        .end(eq(VertxClientSingletons.instrumenter()), eq(request), eq(null), error.capture());
    assertThat(error.getValue()).isInstanceOf(StreamResetException.class).hasCause(cause);
    assertThat(((StreamResetException) error.getValue()).getCode()).isEqualTo(8);
  }

  @Test
  void pendingOrFailedResetDoesNotEndSpan() {
    HttpClientRequest request = mock(HttpClientRequest.class);
    Contexts contexts = mock(Contexts.class);
    VertxClientSingletons.CONTEXTS.set(request, contexts);
    Promise<Void> reset = Promise.promise();

    HttpRequestInstrumentation.ResetAdvice.onExit(request, 8, null, reset.future());
    verify(contexts, never()).end(any(), any(), any(), any());
    reset.fail("reset rejected");
    verify(contexts, never()).end(any(), any(), any(), any());
  }

  @Test
  void acceptedResetExportsCauseOnlyOnce() {
    HttpClientRequest request = mock(HttpClientRequest.class);
    Throwable cause = new IllegalStateException("distinctive reset cause");
    InMemorySpanExporter exporter = InMemorySpanExporter.create();
    try (SdkTracerProvider provider =
        SdkTracerProvider.builder()
            .addSpanProcessor(SimpleSpanProcessor.create(exporter))
            .build()) {
      OpenTelemetrySdk sdk = OpenTelemetrySdk.builder().setTracerProvider(provider).build();
      Instrumenter<HttpClientRequest, HttpClientResponse> instrumenter =
          Instrumenter.<HttpClientRequest, HttpClientResponse>builder(
                  sdk, "test", ignored -> "reset")
              .buildInstrumenter();
      Context context = instrumenter.start(Context.root(), request);
      Contexts contexts =
          new Contexts(Context.root(), context) {
            @Override
            public void end(
                Instrumenter<HttpClientRequest, HttpClientResponse> ignored,
                HttpClientRequest req,
                @Nullable HttpClientResponse response,
                @Nullable Throwable error) {
              super.end(instrumenter, req, response, error);
            }
          };
      VertxClientSingletons.CONTEXTS.set(request, contexts);

      HttpRequestInstrumentation.ResetAdvice.onExit(request, 8, cause, Future.succeededFuture());
      HttpRequestInstrumentation.ResetAdvice.onExit(request, 8, null, Future.succeededFuture());

      assertThat(exporter.getFinishedSpanItems())
          .singleElement()
          .satisfies(span ->
              assertThat(span.getEvents())
                  .singleElement()
                  .satisfies(event ->
                      assertThat(event.getAttributes().get(EXCEPTION_STACKTRACE))
                          .contains(
                              "Caused by: java.lang.IllegalStateException: distinctive reset cause")));
    }
  }
}
