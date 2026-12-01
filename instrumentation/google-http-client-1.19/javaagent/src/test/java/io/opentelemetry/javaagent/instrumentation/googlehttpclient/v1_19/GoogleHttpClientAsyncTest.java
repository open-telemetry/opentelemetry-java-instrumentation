/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.googlehttpclient.v1_19;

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

import com.google.api.client.http.HttpRequest;
import com.google.api.client.http.HttpResponse;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class GoogleHttpClientAsyncTest extends AbstractGoogleHttpClientTest {

  private final ExecutorService executor = Executors.newFixedThreadPool(4);

  @AfterAll
  void tearDown() {
    executor.shutdown();
  }

  @Override
  protected HttpResponse sendRequest(HttpRequest request) throws Exception {
    return request.executeAsync(executor).get();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void cancellationBeforeExecution(boolean cancelSubmittedTask) throws Exception {
    URI uri = resolveAddress("/success");
    HttpRequest request = buildRequest("GET", uri, emptyMap());
    Queue<Runnable> tasks = new ArrayDeque<>();

    testing.runWithSpan(
        "parent",
        () -> {
          Future<HttpResponse> future = request.executeAsync(tasks::add);
          assertThat(testing.spans()).isEmpty();
          testing.runWithSpan("after submission", () -> {});
          if (cancelSubmittedTask) {
            // An executor draining its queue can cancel the task without running it.
            assertThat(tasks.element())
                .isInstanceOfSatisfying(
                    Future.class, task -> assertThat(task.cancel(false)).isTrue());
          } else {
            assertThat(future.cancel(false)).isTrue();
          }
          assertThat(testing.spans()).hasSize(2);
          assertThat(future.cancel(false)).isFalse();
          assertThat(future.isCancelled()).isTrue();
          assertThat(future.isDone()).isTrue();
          assertThatThrownBy(future::get).isInstanceOf(CancellationException.class);
          assertThatThrownBy(() -> future.get(1, SECONDS))
              .isInstanceOf(CancellationException.class);
          tasks.remove().run();
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasNoParent(),
            span ->
                span.hasName("GET")
                    .hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasStatus(StatusData.unset())
                    .hasAttributesSatisfyingExactly(
                        equalTo(HTTP_REQUEST_METHOD, "GET"),
                        equalTo(URL_FULL, uri.toString()),
                        equalTo(SERVER_ADDRESS, "localhost"),
                        equalTo(SERVER_PORT, uri.getPort()),
                        equalTo(SERVER_SERVICE_NAME, expectedMappedServiceName())),
            span -> span.hasName("after submission").hasParent(trace.getSpan(0))));
  }

  @Test
  void cancellationDuringExecution() throws Exception {
    HttpRequest request = buildRequest("GET", resolveAddress("/success"), emptyMap());
    CountDownLatch started = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    ContextKey<String> workerKey = ContextKey.named("worker");
    Context workerContext = Context.root().with(workerKey, "worker");
    CompletableFuture<String> workerContextAfter = new CompletableFuture<>();
    request.setInterceptor(ignored -> {
      started.countDown();
      try {
        assertThat(release.await(10, SECONDS)).isTrue();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IOException(e);
      }
      throw new IOException("Request failed after cancellation");
    });

    testing.runWithSpan(
        "parent",
        () -> {
          Future<HttpResponse> future =
              request.executeAsync(command ->
                  executor.execute(() -> {
                    try (Scope ignored = workerContext.makeCurrent()) {
                      command.run();
                      workerContextAfter.complete(Context.current().get(workerKey));
                    }
                  }));
          try {
            assertThat(started.await(10, SECONDS)).isTrue();
            assertThat(future.cancel(false)).isTrue();
            assertThat(testing.spans()).hasSize(1);
            testing.runWithSpan("after", () -> {});
          } finally {
            release.countDown();
            assertThat(workerContextAfter.get(10, SECONDS)).isEqualTo("worker");
          }
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasNoParent(),
            span ->
                span.hasName("GET")
                    .hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasStatus(StatusData.unset())
                    .hasAttributesSatisfying(equalTo(ERROR_TYPE, null)),
            span -> span.hasName("after").hasParent(trace.getSpan(0))));
  }

  @Test
  void reuseAfterCancellationAndInlineCompletion() throws Exception {
    HttpRequest request = buildRequest("GET", resolveAddress("/success"), emptyMap());
    Queue<Runnable> tasks = new ArrayDeque<>();

    testing.runWithSpan(
        "parent",
        () -> {
          assertThat(request.executeAsync(tasks::add).cancel(false)).isTrue();
          tasks.remove().run();
          Future<HttpResponse> future = request.executeAsync(Runnable::run);
          assertThat(future.isDone()).isTrue();
          assertThat(future.isCancelled()).isFalse();
          assertThat(future.cancel(false)).isFalse();
          HttpResponse response = future.get(10, SECONDS);
          assertThat(response.getStatusCode()).isEqualTo(200);
          response.disconnect();
          testing.runWithSpan("after", () -> {});
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasNoParent(),
            span ->
                span.hasName("GET")
                    .hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasStatus(StatusData.unset()),
            span ->
                span.hasName("GET")
                    .hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasStatus(StatusData.unset()),
            span -> span.hasKind(SpanKind.SERVER).hasParent(trace.getSpan(2)),
            span -> span.hasName("after").hasParent(trace.getSpan(0))));
  }

  @Test
  void submissionFailure() throws Exception {
    HttpRequest request = buildRequest("GET", resolveAddress("/success"), emptyMap());
    RejectedExecutionException failure = new RejectedExecutionException();

    testing.runWithSpan(
        "parent",
        () -> {
          assertThatThrownBy(() ->
                  request.executeAsync(command -> {
                    throw failure;
                  }))
              .isSameAs(failure);
          testing.runWithSpan("after", () -> {});
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasNoParent(),
            span ->
                span.hasName("GET")
                    .hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasStatus(StatusData.error()),
            span -> span.hasName("after").hasParent(trace.getSpan(0))));
  }
}
