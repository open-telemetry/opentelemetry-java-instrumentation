/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0;

import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.sun.net.httpserver.HttpServer;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.net.InetSocketAddress;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.asynchttpclient.AsyncCompletionHandler;
import org.asynchttpclient.AsyncHandler;
import org.asynchttpclient.AsyncHttpClient;
import org.asynchttpclient.Dsl;
import org.asynchttpclient.HttpResponseStatus;
import org.asynchttpclient.ListenableFuture;
import org.asynchttpclient.Response;
import org.asynchttpclient.netty.NettyResponseFuture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AsyncHttpClientCancellationTest {

  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  private static final ContextKey<String> CONTEXT_KEY = ContextKey.named("callback-value");

  @Test
  void cancellationAfterReentrantHandlerReuseDoesNotEndNewRequest() throws Exception {
    assumeTrue(testLatestDeps());

    CountDownLatch firstReceived = new CountDownLatch(1);
    CountDownLatch firstRelease = new CountDownLatch(1);
    CountDownLatch firstCompletionPathFinished = new CountDownLatch(1);
    CountDownLatch reuseReceived = new CountDownLatch(1);
    CountDownLatch reuseRelease = new CountDownLatch(1);
    HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          boolean reuse = exchange.getRequestURI().getPath().equals("/reuse");
          (reuse ? reuseReceived : firstReceived).countDown();
          try {
            if (!(reuse ? reuseRelease : firstRelease).await(10, SECONDS)) {
              throw new IllegalStateException("response was not released");
            }
            exchange.sendResponseHeaders(200, -1);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
          } finally {
            exchange.close();
          }
        });
    server.start();
    try (AsyncHttpClient client = Dsl.asyncHttpClient()) {
      AtomicBoolean firstCallback = new AtomicBoolean(true);
      AtomicReference<CompletableFuture<Response>> conversion = new AtomicReference<>();
      AtomicReference<Executor> completionExecutor = new AtomicReference<>();
      AtomicReference<ListenableFuture<Response>> reusedRequest = new AtomicReference<>();
      AsyncCompletionHandler<Response> handler =
          new AsyncCompletionHandler<Response>() {
            @Override
            public Response onCompleted(Response response) {
              if (firstCallback.compareAndSet(true, false)) {
                assertThat(conversion.get().cancel(false)).isTrue();
                reusedRequest.set(
                    client
                        .prepareGet("http://localhost:" + server.getAddress().getPort() + "/reuse")
                        .execute(this));
                completionExecutor.get().execute(firstCompletionPathFinished::countDown);
              }
              return response;
            }
          };
      ListenableFuture<Response> request =
          testing.runWithSpan(
              "parent",
              () ->
                  client
                      .prepareGet("http://localhost:" + server.getAddress().getPort() + "/")
                      .execute(handler));
      assertThat(firstReceived.await(10, SECONDS)).isTrue();
      conversion.set(request.toCompletableFuture());
      completionExecutor.set(((NettyResponseFuture<?>) request).channel().eventLoop());

      firstRelease.countDown();
      assertThat(reuseReceived.await(10, SECONDS)).isTrue();
      assertThat(firstCompletionPathFinished.await(10, SECONDS)).isTrue();
      assertThat(testing.spans()).filteredOn(span -> span.getKind() == SpanKind.CLIENT).hasSize(1);

      reuseRelease.countDown();
      assertThat(reusedRequest.get().get(10, SECONDS).getStatusCode()).isEqualTo(200);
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
                      .hasStatus(StatusData.unset())));
    } finally {
      firstRelease.countDown();
      reuseRelease.countDown();
      server.stop(0);
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void cancellationDoesNotAbortRequest(boolean cancelDependent) throws Exception {
    CountDownLatch received = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    CountDownLatch reuseReceived = new CountDownLatch(1);
    CountDownLatch reuseRelease = new CountDownLatch(1);
    HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          boolean reuse = exchange.getRequestURI().getPath().equals("/reuse");
          (reuse ? reuseReceived : received).countDown();
          try {
            if (!(reuse ? reuseRelease : release).await(10, SECONDS)) {
              throw new IllegalStateException("response was not released");
            }
            exchange.sendResponseHeaders(200, -1);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
          } finally {
            exchange.close();
          }
        });
    server.start();
    try (AsyncHttpClient client = Dsl.asyncHttpClient()) {
      CompletableFuture<Response> requestCompleted = new CompletableFuture<>();
      CompletableFuture<Integer> responseStatus = new CompletableFuture<>();
      AsyncCompletionHandler<Response> handler =
          new AsyncCompletionHandler<Response>() {
            @Override
            public AsyncHandler.State onStatusReceived(HttpResponseStatus status) throws Exception {
              responseStatus.complete(status.getStatusCode());
              return super.onStatusReceived(status);
            }

            @Override
            public Response onCompleted(Response response) {
              requestCompleted.complete(response);
              return response;
            }

            @Override
            public void onThrowable(Throwable throwable) {
              requestCompleted.completeExceptionally(throwable);
            }
          };
      ListenableFuture<Response> request =
          testing.runWithSpan(
              "parent",
              () ->
                  client
                      .prepareGet("http://localhost:" + server.getAddress().getPort() + "/")
                      .execute(handler));
      assertThat(received.await(10, SECONDS)).isTrue();

      CompletableFuture<Response> converted;
      try (Scope ignored = Context.current().with(CONTEXT_KEY, "captured").makeCurrent()) {
        converted = testing.runWithSpan("conversion", request::toCompletableFuture);
      }
      CompletableFuture<Response> otherConversion = request.toCompletableFuture();
      CompletableFuture<String> callback =
          converted.handle((response, error) ->
              testing.runWithSpan("callback", () -> Context.current().get(CONTEXT_KEY)));
      CompletableFuture<Response> cancelled =
          cancelDependent ? converted.thenApply(response -> response) : converted;

      testing.runWithSpan(
          "canceller",
          () -> {
            try (Scope ignored = Context.current().with(CONTEXT_KEY, "unrelated").makeCurrent()) {
              assertThat(cancelled.cancel(false)).isTrue();
              assertThat(cancelled.isCancelled()).isTrue();
              assertThat(Context.current().get(CONTEXT_KEY)).isEqualTo("unrelated");
              testing.runWithSpan("after-cancel", () -> {});
            }
          });

      assertThat(request.isCancelled()).isFalse();
      assertThat(request.isDone()).isFalse();
      assertThat(testing.spans()).noneMatch(span -> span.getKind() == SpanKind.CLIENT);
      assertThat(converted.isCancelled()).isEqualTo(!cancelDependent);
      if (testLatestDeps()) {
        // Newer AHC versions return their shared completion future, not a new conversion.
        assertThat(otherConversion.isCancelled()).isEqualTo(!cancelDependent);
      } else {
        assertThat(otherConversion.isDone()).isFalse();
      }
      release.countDown();
      assertThat(responseStatus.get(10, SECONDS)).isEqualTo(200);
      await().until(request::isDone);
      if (cancelDependent || !testLatestDeps()) {
        assertThat(requestCompleted.get(10, SECONDS).getStatusCode()).isEqualTo(200);
      }
      assertThat(callback.get(10, SECONDS)).isEqualTo("captured");
      if (cancelDependent || !testLatestDeps()) {
        assertThat(otherConversion.get(10, SECONDS).getStatusCode()).isEqualTo(200);
      }
      if (cancelDependent) {
        assertThat(converted.get(10, SECONDS).getStatusCode()).isEqualTo(200);
        assertThat(converted.cancel(false)).isFalse();
        assertThat(converted.isCancelled()).isFalse();
      }
      assertThat(request.isCancelled()).isFalse();

      testing.waitAndAssertTraces(
          trace ->
              trace.hasSpansSatisfyingExactly(
                  span -> span.hasName("parent").hasNoParent(),
                  span ->
                      span.hasName("GET")
                          .hasKind(SpanKind.CLIENT)
                          .hasParent(trace.getSpan(0))
                          .hasStatus(
                              !cancelDependent && testLatestDeps()
                                  ? StatusData.error()
                                  : StatusData.unset())),
          trace ->
              trace.hasSpansSatisfyingExactly(
                  span -> span.hasName("conversion").hasNoParent(),
                  span -> span.hasName("callback").hasParent(trace.getSpan(0))),
          trace ->
              trace.hasSpansSatisfyingExactly(
                  span -> span.hasName("canceller").hasNoParent(),
                  span -> span.hasName("after-cancel").hasParent(trace.getSpan(0))));

      if (!cancelDependent) {
        testing.clearData();
        ListenableFuture<Response> reusedRequest =
            testing.runWithSpan(
                "reuse-parent",
                () ->
                    client
                        .prepareGet("http://localhost:" + server.getAddress().getPort() + "/reuse")
                        .execute(handler));
        assertThat(reuseReceived.await(10, SECONDS)).isTrue();
        assertThat(request.toCompletableFuture().isCancelled()).isEqualTo(testLatestDeps());
        if (testLatestDeps()) {
          assertThatThrownBy(request::get).isInstanceOf(CancellationException.class);
          assertThatThrownBy(() -> request.get(10, SECONDS))
              .isInstanceOf(CancellationException.class);
        } else {
          assertThat(request.get().getStatusCode()).isEqualTo(200);
          assertThat(request.get(10, SECONDS).getStatusCode()).isEqualTo(200);
        }
        assertThat(reusedRequest.isDone()).isFalse();
        assertThat(testing.spans()).noneMatch(span -> span.getKind() == SpanKind.CLIENT);
        reuseRelease.countDown();
        assertThat(reusedRequest.toCompletableFuture().get(10, SECONDS).getStatusCode())
            .isEqualTo(200);
        testing.waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("reuse-parent").hasNoParent(),
                span ->
                    span.hasName("GET")
                        .hasKind(SpanKind.CLIENT)
                        .hasParent(trace.getSpan(0))
                        .hasStatus(StatusData.unset())));
      }
    } finally {
      release.countDown();
      reuseRelease.countDown();
      server.stop(0);
    }
  }
}
