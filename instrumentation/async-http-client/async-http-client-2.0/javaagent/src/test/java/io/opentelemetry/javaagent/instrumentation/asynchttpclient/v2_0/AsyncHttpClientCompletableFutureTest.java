/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0;

import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PROTOCOL_VERSION;
import static java.util.Collections.emptyMap;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.util.concurrent.EventExecutor;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientResult;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientTestOptions;
import io.opentelemetry.sdk.testing.assertj.SpanDataAssert;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.asynchttpclient.AsyncCompletionHandler;
import org.asynchttpclient.AsyncHandler;
import org.asynchttpclient.AsyncHttpClient;
import org.asynchttpclient.DefaultAsyncHttpClient;
import org.asynchttpclient.DefaultAsyncHttpClientConfig;
import org.asynchttpclient.Dsl;
import org.asynchttpclient.HttpResponseBodyPart;
import org.asynchttpclient.HttpResponseStatus;
import org.asynchttpclient.ListenableFuture;
import org.asynchttpclient.Request;
import org.asynchttpclient.RequestBuilder;
import org.asynchttpclient.Response;
import org.asynchttpclient.filter.FilterContext;
import org.asynchttpclient.filter.FilterContext.FilterContextBuilder;
import org.asynchttpclient.filter.RequestFilter;
import org.asynchttpclient.filter.ResponseFilter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AsyncHttpClientCompletableFutureTest extends AsyncHttpClientTest {

  @Test
  void cancelRequestUsesHandler() throws Exception {
    URI uri = resolveAddress("/success");
    CountDownLatch statusReceived = new CountDownLatch(1);
    CountDownLatch releaseResponse = new CountDownLatch(1);
    CountDownLatch handlerCalled = new CountDownLatch(1);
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
                  public void onThrowable(Throwable throwable) {
                    handlerCalled.countDown();
                  }

                  @Override
                  public Response onCompleted(Response response) {
                    return response;
                  }
                });
    try {
      assertThat(statusReceived.await(10, SECONDS)).isTrue();
      assertThat(request.cancel(true)).isTrue();
      assertThat(request.isCancelled()).isTrue();
      assertThat(handlerCalled.await(10, SECONDS)).isTrue();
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
    });
  }

  @Test
  void sameHandlerDelegatingFutureGetPreservesProtocolMetadata() throws Exception {
    URI uri = resolveAddress("/redirect");
    try (AsyncHttpClient client =
        new SameHandlerDelegatingAsyncHttpClient(Dsl.config().setFollowRedirect(true))) {
      ListenableFuture<Response> request =
          client.executeRequest(
              buildRequest("GET", uri, emptyMap()),
              new AsyncCompletionHandler<Response>() {
                @Override
                public Response onCompleted(Response response) {
                  return response;
                }
              });
      assertThat(request.get(10, SECONDS).getStatusCode()).isEqualTo(200);
      testing.waitAndAssertTraces(trace -> {
        trace.hasSpansSatisfyingExactly(
            span -> assertClientSpan(span, uri, "GET", 200, null).hasStatus(StatusData.unset()),
            span -> assertServerSpan(span).hasParent(trace.getSpan(0)),
            span -> assertServerSpan(span).hasParent(trace.getSpan(0)));
      });
    }
  }

  @Test
  void cancelledCompletionFutureEndsSpan() throws Exception {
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
    ContextKey<String> key = ContextKey.named("conversion");
    CompletableFuture<Response> future;
    try (Scope ignored = Context.current().with(key, "caller").makeCurrent()) {
      future = request.toCompletableFuture();
    }
    CompletableFuture<String> callback =
        future.handle((response, error) -> Context.current().get(key));
    boolean shared = testLatestDeps() || Boolean.getBoolean("testAhc2031");
    try {
      assertThat(statusReceived.await(10, SECONDS)).isTrue();
      assertThat(future.cancel(true)).isTrue();
      assertThat(callback.get(10, SECONDS)).isEqualTo("caller");
      assertThat(Context.current().get(key)).isNull();
      assertThat(request.isCancelled()).isFalse();
      assertThat(request.toCompletableFuture().isCancelled()).isEqualTo(shared);
      assertThat(testing.spans().stream().filter(span -> span.getKind() == SpanKind.CLIENT))
          .isEmpty();
    } finally {
      releaseResponse.countDown();
    }
    if (!shared) {
      assertThat(request.get(10, SECONDS).getStatusCode()).isEqualTo(200);
    }

    testing.waitAndAssertTraces(trace -> {
      trace.hasSpansSatisfyingExactly(
          span -> {
            if (shared) {
              assertCancelledCompletion(span);
            } else {
              assertClientSpan(span, uri, "GET", 200, null)
                  .hasStatus(StatusData.unset())
                  .hasEventsSatisfyingExactly();
            }
          },
          span -> assertServerSpan(span).hasParent(trace.getSpan(0)));
      assertThat(trace.getSpan(0).getInstrumentationScopeInfo().getName())
          .isEqualTo("io.opentelemetry.async-http-client-2.0");
    });
    assertThat(request.isCancelled()).isFalse();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void cancelledBeforeExecuteRequestReturns(boolean wrapped) throws Exception {
    assumeTrue(testLatestDeps() || Boolean.getBoolean("testAhc2031"));

    URI uri = resolveAddress("/success");
    CountDownLatch cancelled = new CountDownLatch(1);
    NioEventLoopGroup eventLoop = new NioEventLoopGroup(1);
    try (AsyncHttpClient client =
        new DefaultAsyncHttpClient(Dsl.config().setEventLoopGroup(eventLoop).build()) {
          @Override
          public <T> ListenableFuture<T> executeRequest(Request request, AsyncHandler<T> handler) {
            ListenableFuture<T> nativeFuture = super.executeRequest(request, handler);
            ListenableFuture<T> result =
                wrapped ? new CachedConversionFuture<>(nativeFuture) : nativeFuture;
            assertThat(result.toCompletableFuture().cancel(false)).isTrue();
            cancelled.countDown();
            awaitContentProcessed(result, eventLoop.next());
            return result;
          }
        }) {
      ListenableFuture<Response> request =
          client.executeRequest(
              buildRequest("GET", uri, emptyMap()),
              new AsyncCompletionHandler<Response>() {
                @Override
                public State onStatusReceived(HttpResponseStatus status) throws Exception {
                  if (!cancelled.await(10, SECONDS)) {
                    throw new IllegalStateException("Timed out waiting for cancellation");
                  }
                  return super.onStatusReceived(status);
                }

                @Override
                public Response onCompleted(Response response) {
                  return response;
                }
              });
      assertThat(request.isCancelled()).isFalse();
      testing.waitAndAssertTraces(trace -> {
        trace.hasSpansSatisfyingExactly(
            AsyncHttpClientCompletableFutureTest::assertCancelledCompletion,
            span -> assertServerSpan(span).hasParent(trace.getSpan(0)));
      });
    } finally {
      cancelled.countDown();
      assertThat(eventLoop.shutdownGracefully().await(10, SECONDS)).isTrue();
    }
  }

  @Test
  void cancelledCompletionFutureWithResponseFilterEndsSpan() throws Exception {
    assumeTrue(testLatestDeps() || Boolean.getBoolean("testAhc2031"));

    URI uri = resolveAddress("/success");
    CountDownLatch wrapperInstalled = new CountDownLatch(1);
    CountDownLatch statusReceived = new CountDownLatch(1);
    CountDownLatch releaseResponse = new CountDownLatch(1);
    AtomicInteger completed = new AtomicInteger();
    ResponseFilter responseFilter =
        new ResponseFilter() {
          @Override
          public <T> FilterContext<T> filter(FilterContext<T> filterContext) {
            @SuppressWarnings("unchecked")
            AsyncCompletionHandler<T> handler =
                (AsyncCompletionHandler<T>) filterContext.getAsyncHandler();
            FilterContextBuilder<T> builder = new FilterContextBuilder<>(filterContext);
            builder.asyncHandler(new DelegatingHandler<>(handler));
            wrapperInstalled.countDown();
            return builder.build();
          }
        };
    try (AsyncHttpClient client =
        Dsl.asyncHttpClient(Dsl.config().addResponseFilter(responseFilter))) {
      ListenableFuture<Response> request =
          client.executeRequest(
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
                  completed.incrementAndGet();
                  return response;
                }
              });
      CompletableFuture<Response> future = request.toCompletableFuture();
      try {
        assertThat(wrapperInstalled.await(10, SECONDS)).isTrue();
        assertThat(statusReceived.await(10, SECONDS)).isTrue();
        assertThat(future.cancel(true)).isTrue();
        assertThat(request.isCancelled()).isFalse();
      } finally {
        releaseResponse.countDown();
      }
      assertThat(request.toCompletableFuture().isCancelled()).isTrue();

      testing.waitAndAssertTraces(trace -> {
        trace.hasSpansSatisfyingExactly(
            AsyncHttpClientCompletableFutureTest::assertCancelledCompletion,
            span -> assertServerSpan(span).hasParent(trace.getSpan(0)));
      });
      assertThat(completed.get()).isZero();
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "direct",
        "same-handler",
        "decorated-handler",
        "wrapped-future",
        "cached-native-conversion",
        "multi-level-wrapped-future",
        "unrelated-before-return"
      })
  void cancelledCompletionFutureWithRequestFilterEndsSpan(String mode) throws Exception {
    assumeTrue(testLatestDeps() || Boolean.getBoolean("testAhc2031"));

    URI uri = resolveAddress("/success");
    CountDownLatch wrapperInstalled = new CountDownLatch(1);
    CountDownLatch statusReceived = new CountDownLatch(1);
    CountDownLatch releaseResponse = new CountDownLatch(1);
    CountDownLatch unrelatedStatusReceived = new CountDownLatch(1);
    CountDownLatch releaseUnrelatedResponse = new CountDownLatch(1);
    AtomicReference<ListenableFuture<Response>> unrelatedRequest = new AtomicReference<>();
    AtomicReference<EventExecutor> unrelatedEventLoop = new AtomicReference<>();
    AtomicReference<EventExecutor> returnedEventLoop = new AtomicReference<>();
    AtomicInteger completed = new AtomicInteger();
    RequestFilter requestFilter =
        new RequestFilter() {
          @Override
          public <T> FilterContext<T> filter(FilterContext<T> filterContext) {
            @SuppressWarnings("unchecked")
            AsyncCompletionHandler<T> handler =
                (AsyncCompletionHandler<T>) filterContext.getAsyncHandler();
            FilterContextBuilder<T> builder = new FilterContextBuilder<>(filterContext);
            builder.asyncHandler(new DelegatingHandler<>(handler));
            wrapperInstalled.countDown();
            return builder.build();
          }
        };
    NioEventLoopGroup eventLoop = new NioEventLoopGroup(2);
    try (AsyncHttpClient client =
        createClient(
            mode,
            requestFilter,
            unrelatedStatusReceived,
            releaseUnrelatedResponse,
            unrelatedRequest,
            eventLoop,
            unrelatedEventLoop)) {
      ListenableFuture<Response> request =
          client.executeRequest(
              buildRequest("GET", uri, emptyMap()),
              new AsyncCompletionHandler<Response>() {
                @Override
                public State onStatusReceived(HttpResponseStatus status) throws Exception {
                  if (mode.equals("unrelated-before-return")) {
                    returnedEventLoop.set(currentEventLoop(eventLoop));
                  }
                  statusReceived.countDown();
                  if (!releaseResponse.await(10, SECONDS)) {
                    throw new IllegalStateException("Timed out waiting to release response");
                  }
                  return super.onStatusReceived(status);
                }

                @Override
                public Response onCompleted(Response response) {
                  completed.incrementAndGet();
                  return response;
                }

                @Override
                public void onThrowable(Throwable throwable) {
                  completed.incrementAndGet();
                }
              });
      try {
        assertThat(wrapperInstalled.await(10, SECONDS)).isTrue();
        assertThat(statusReceived.await(10, SECONDS)).isTrue();
        if (mode.equals("unrelated-before-return")) {
          assertThat(unrelatedStatusReceived.await(10, SECONDS)).isTrue();
          CompletableFuture<Response> unrelatedFuture =
              unrelatedRequest.get().toCompletableFuture();
          assertThat(unrelatedFuture.cancel(true)).isTrue();
          releaseUnrelatedResponse.countDown();
          awaitContentProcessed(unrelatedRequest.get(), unrelatedEventLoop.get());
          assertThat(testing.spans().stream().filter(span -> span.getKind() == SpanKind.CLIENT))
              .isEmpty();
        }
        CompletableFuture<Response> future = request.toCompletableFuture();
        assertThat(future.cancel(true)).isTrue();
        assertThat(request.isCancelled()).isFalse();
      } finally {
        releaseResponse.countDown();
        releaseUnrelatedResponse.countDown();
      }
      assertThat(request.toCompletableFuture().isCancelled()).isTrue();
      if (mode.equals("unrelated-before-return")) {
        awaitContentProcessed(request, returnedEventLoop.get());
      }

      testing.waitAndAssertTraces(trace -> {
        if (mode.equals("unrelated-before-return")) {
          trace.hasSpansSatisfyingExactly(
              AsyncHttpClientCompletableFutureTest::assertCancelledCompletion,
              span -> assertServerSpan(span).hasParent(trace.getSpan(0)),
              span -> assertServerSpan(span).hasParent(trace.getSpan(0)));
        } else {
          trace.hasSpansSatisfyingExactly(
              AsyncHttpClientCompletableFutureTest::assertCancelledCompletion,
              span -> assertServerSpan(span).hasParent(trace.getSpan(0)));
        }
      });
      assertThat(completed.get()).isZero();
      assertThat(request.isCancelled()).isFalse();
    } finally {
      releaseResponse.countDown();
      releaseUnrelatedResponse.countDown();
      assertThat(eventLoop.shutdownGracefully().await(10, SECONDS)).isTrue();
    }
  }

  private static void awaitContentProcessed(ListenableFuture<?> request, EventExecutor eventLoop) {
    // AHC marks the request done before getContent/loadContent runs on this event loop.
    await().atMost(Duration.ofSeconds(10)).until(request::isDone);
    assertThat(eventLoop.submit(() -> {}).awaitUninterruptibly(10, SECONDS)).isTrue();
  }

  private static void assertCancelledCompletion(SpanDataAssert span) {
    span.hasName("GET")
        .hasKind(SpanKind.CLIENT)
        .hasStatus(StatusData.unset())
        .hasEventsSatisfyingExactly()
        .hasAttributesSatisfying(attributes -> {
          assertThat(attributes).containsEntry(NETWORK_PROTOCOL_VERSION, "1.1");
          assertThat(attributes.asMap()).doesNotContainKeys(ERROR_TYPE, HTTP_RESPONSE_STATUS_CODE);
        });
  }

  @Test
  void reentrantHandlerCancellation() throws Exception {
    assumeTrue(testLatestDeps() || Boolean.getBoolean("testAhc2031"));

    URI uri = resolveAddress("/success");
    CountDownLatch firstStatus = new CountDownLatch(1);
    CountDownLatch releaseFirst = new CountDownLatch(1);
    CountDownLatch secondStatus = new CountDownLatch(1);
    CountDownLatch releaseSecond = new CountDownLatch(1);
    AtomicInteger statusCount = new AtomicInteger();
    AtomicInteger completionCount = new AtomicInteger();
    AtomicReference<ListenableFuture<Response>> firstRequest = new AtomicReference<>();
    AtomicReference<ListenableFuture<Response>> secondRequest = new AtomicReference<>();
    NioEventLoopGroup eventLoop = new NioEventLoopGroup(1);
    try (AsyncHttpClient client =
        new SameHandlerDelegatingAsyncHttpClient(Dsl.config().setEventLoopGroup(eventLoop))) {
      AsyncCompletionHandler<Response> handler =
          new AsyncCompletionHandler<Response>() {
            @Override
            public State onStatusReceived(HttpResponseStatus status) throws Exception {
              if (statusCount.getAndIncrement() == 0) {
                firstStatus.countDown();
                if (!releaseFirst.await(10, SECONDS)) {
                  throw new IllegalStateException("Timed out waiting to release first response");
                }
              } else {
                secondStatus.countDown();
                if (!releaseSecond.await(10, SECONDS)) {
                  throw new IllegalStateException("Timed out waiting to release second response");
                }
              }
              return super.onStatusReceived(status);
            }

            @Override
            public Response onCompleted(Response response) {
              if (completionCount.getAndIncrement() == 0) {
                secondRequest.set(
                    client.executeRequest(buildRequest("GET", uri, emptyMap()), this));
                if (!firstRequest.get().toCompletableFuture().cancel(true)) {
                  throw new IllegalStateException("First conversion was not cancelled");
                }
              }
              return response;
            }
          };
      firstRequest.set(client.executeRequest(buildRequest("GET", uri, emptyMap()), handler));
      try {
        assertThat(firstStatus.await(10, SECONDS)).isTrue();
        releaseFirst.countDown();
        assertThat(secondStatus.await(10, SECONDS)).isTrue();
        assertThat(firstRequest.get().toCompletableFuture().isCancelled()).isTrue();
        assertThat(firstRequest.get().isCancelled()).isFalse();
        assertThat(testing.spans().stream().filter(span -> span.getKind() == SpanKind.CLIENT))
            .hasSize(1);
      } finally {
        releaseFirst.countDown();
        releaseSecond.countDown();
      }
      assertThat(secondRequest.get().get(10, SECONDS).getStatusCode()).isEqualTo(200);
      testing.waitForTraces(2);
      assertThat(testing.spans().stream().filter(span -> span.getKind() == SpanKind.CLIENT))
          .hasSize(2)
          .allSatisfy(span -> {
            assertThat(span.getStatus()).isEqualTo(StatusData.unset());
            assertThat(span.getAttributes().get(HTTP_RESPONSE_STATUS_CODE)).isEqualTo(200L);
          });
    } finally {
      assertThat(eventLoop.shutdownGracefully().await(10, SECONDS)).isTrue();
    }
  }

  @Test
  void nativeCancellationCanReuseHandler() throws Exception {
    URI uri = resolveAddress("/success");
    AtomicReference<ListenableFuture<Response>> secondRequest = new AtomicReference<>();
    CountDownLatch secondCompleted = new CountDownLatch(1);
    AsyncCompletionHandler<Response> handler =
        new AsyncCompletionHandler<Response>() {
          @Override
          public Response onCompleted(Response response) {
            secondCompleted.countDown();
            return response;
          }

          @Override
          public void onThrowable(Throwable throwable) {
            secondRequest.set(
                getClient(uri).executeRequest(buildRequest("GET", uri, emptyMap()), this));
          }
        };
    ListenableFuture<Response> firstRequest =
        getClient(uri).executeRequest(buildRequest("GET", uri, emptyMap()), handler);

    assertThat(firstRequest.cancel(true)).isTrue();
    assertThat(firstRequest.isCancelled()).isTrue();
    assertThat(secondRequest.get()).isNotNull();
    assertThat(secondRequest.get().get(10, SECONDS).getStatusCode()).isEqualTo(200);
    assertThat(secondCompleted.await(10, SECONDS)).isTrue();
    testing.waitForTraces(2);
    assertThat(testing.spans().stream().filter(span -> span.getKind() == SpanKind.CLIENT))
        .hasSize(2);
  }

  @Override
  protected void configure(HttpClientTestOptions.Builder optionsBuilder) {
    super.configure(optionsBuilder);

    optionsBuilder.setHasSendRequest(false);
    optionsBuilder.disableTestRedirects();
  }

  private static AsyncHttpClient createClient(
      String mode,
      RequestFilter requestFilter,
      CountDownLatch unrelatedStatusReceived,
      CountDownLatch releaseUnrelatedResponse,
      AtomicReference<ListenableFuture<Response>> unrelatedRequest,
      NioEventLoopGroup eventLoop,
      AtomicReference<EventExecutor> unrelatedEventLoop) {
    if (mode.equals("direct")) {
      return Dsl.asyncHttpClient(Dsl.config().addRequestFilter(requestFilter));
    }
    if (mode.equals("multi-level-wrapped-future") || mode.equals("unrelated-before-return")) {
      return new ChildDelegatingAsyncHttpClient(
          requestFilter,
          mode.equals("unrelated-before-return"),
          unrelatedStatusReceived,
          releaseUnrelatedResponse,
          unrelatedRequest,
          eventLoop,
          unrelatedEventLoop);
    }

    boolean decorateHandler =
        mode.equals("decorated-handler")
            || mode.equals("wrapped-future")
            || mode.equals("cached-native-conversion");
    return new DefaultAsyncHttpClient(Dsl.config().addRequestFilter(requestFilter).build()) {
      @Override
      public <T> ListenableFuture<T> executeRequest(Request request, AsyncHandler<T> handler) {
        AsyncHandler<T> sdkHandler = handler;
        if (decorateHandler) {
          @SuppressWarnings("unchecked")
          AsyncCompletionHandler<T> completionHandler = (AsyncCompletionHandler<T>) handler;
          sdkHandler = new DelegatingHandler<>(completionHandler);
        }
        ListenableFuture<T> result =
            super.executeRequest(
                new RequestBuilder(request.getMethod())
                    .setUri(request.getUri())
                    .setHeaders(request.getHeaders())
                    .build(),
                sdkHandler);
        if (mode.equals("cached-native-conversion")) {
          return new CachedConversionFuture<>(result);
        }
        return mode.equals("wrapped-future") ? new DelegatingFuture<>(result) : result;
      }
    };
  }

  private static class ParentDelegatingAsyncHttpClient extends DefaultAsyncHttpClient {

    private ParentDelegatingAsyncHttpClient(
        RequestFilter requestFilter, NioEventLoopGroup eventLoop) {
      super(Dsl.config().addRequestFilter(requestFilter).setEventLoopGroup(eventLoop).build());
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> ListenableFuture<T> executeRequest(Request request, AsyncHandler<T> handler) {
      AsyncCompletionHandler<T> completionHandler = (AsyncCompletionHandler<T>) handler;
      return new DelegatingFuture<>(
          super.executeRequest(copyRequest(request), new DelegatingHandler<>(completionHandler)));
    }
  }

  private static final class ChildDelegatingAsyncHttpClient
      extends ParentDelegatingAsyncHttpClient {

    private final boolean submitUnrelatedRequest;
    private final CountDownLatch unrelatedStatusReceived;
    private final CountDownLatch releaseUnrelatedResponse;
    private final AtomicReference<ListenableFuture<Response>> unrelatedRequest;
    private final NioEventLoopGroup eventLoop;
    private final AtomicReference<EventExecutor> unrelatedEventLoop;

    private ChildDelegatingAsyncHttpClient(
        RequestFilter requestFilter,
        boolean submitUnrelatedRequest,
        CountDownLatch unrelatedStatusReceived,
        CountDownLatch releaseUnrelatedResponse,
        AtomicReference<ListenableFuture<Response>> unrelatedRequest,
        NioEventLoopGroup eventLoop,
        AtomicReference<EventExecutor> unrelatedEventLoop) {
      super(requestFilter, eventLoop);
      this.submitUnrelatedRequest = submitUnrelatedRequest;
      this.unrelatedStatusReceived = unrelatedStatusReceived;
      this.releaseUnrelatedResponse = releaseUnrelatedResponse;
      this.unrelatedRequest = unrelatedRequest;
      this.eventLoop = eventLoop;
      this.unrelatedEventLoop = unrelatedEventLoop;
    }

    @Override
    public <T> ListenableFuture<T> executeRequest(Request request, AsyncHandler<T> handler) {
      if (submitUnrelatedRequest) {
        unrelatedRequest.set(
            super.executeRequest(
                copyRequest(request),
                new AsyncCompletionHandler<Response>() {
                  @Override
                  public State onStatusReceived(HttpResponseStatus status) throws Exception {
                    unrelatedEventLoop.set(currentEventLoop(eventLoop));
                    unrelatedStatusReceived.countDown();
                    if (!releaseUnrelatedResponse.await(10, SECONDS)) {
                      throw new IllegalStateException(
                          "Timed out waiting to release unrelated response");
                    }
                    return super.onStatusReceived(status);
                  }

                  @Override
                  public Response onCompleted(Response response) {
                    return response;
                  }
                }));
      }
      return super.executeRequest(copyRequest(request), handler);
    }
  }

  private static EventExecutor currentEventLoop(NioEventLoopGroup eventLoop) {
    for (EventExecutor executor : eventLoop) {
      if (executor.inEventLoop()) {
        return executor;
      }
    }
    throw new IllegalStateException("Not on the client event loop");
  }

  private static Request copyRequest(Request request) {
    return new RequestBuilder(request.getMethod())
        .setUri(request.getUri())
        .setHeaders(request.getHeaders())
        .build();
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

  private static final class SameHandlerDelegatingAsyncHttpClient extends DefaultAsyncHttpClient {
    private SameHandlerDelegatingAsyncHttpClient(DefaultAsyncHttpClientConfig.Builder config) {
      super(config.build());
    }

    @Override
    public <T> ListenableFuture<T> executeRequest(Request request, AsyncHandler<T> handler) {
      try (Scope ignored =
          Context.current().with(ContextKey.named("test-key"), "value").makeCurrent()) {
        return new DelegatingFuture<>(super.executeRequest(copyRequest(request), handler));
      }
    }
  }

  private static class DelegatingFuture<T> implements ListenableFuture<T> {
    private final ListenableFuture<T> delegate;

    private DelegatingFuture(ListenableFuture<T> delegate) {
      this.delegate = delegate;
    }

    @Override
    public void done() {
      delegate.done();
    }

    @Override
    public void abort(Throwable throwable) {
      delegate.abort(throwable);
    }

    @Override
    public void touch() {
      delegate.touch();
    }

    @Override
    public ListenableFuture<T> addListener(Runnable listener, Executor executor) {
      delegate.addListener(listener, executor);
      return this;
    }

    @Override
    public CompletableFuture<T> toCompletableFuture() {
      return delegate.toCompletableFuture();
    }

    @Override
    public boolean cancel(boolean mayInterruptIfRunning) {
      return delegate.cancel(mayInterruptIfRunning);
    }

    @Override
    public boolean isCancelled() {
      return delegate.isCancelled();
    }

    @Override
    public boolean isDone() {
      return delegate.isDone();
    }

    @Override
    public T get() throws InterruptedException, ExecutionException {
      return delegate.get();
    }

    @Override
    public T get(long timeout, TimeUnit unit)
        throws InterruptedException, ExecutionException, TimeoutException {
      return delegate.get(timeout, unit);
    }
  }

  private static final class CachedConversionFuture<T> extends DelegatingFuture<T> {
    private final CompletableFuture<T> completionFuture;

    private CachedConversionFuture(ListenableFuture<T> delegate) {
      super(delegate);
      completionFuture = delegate.toCompletableFuture();
    }

    @Override
    public CompletableFuture<T> toCompletableFuture() {
      return completionFuture;
    }
  }

  private static final class DelegatingHandler<T> extends AsyncCompletionHandler<T> {
    private final AsyncCompletionHandler<T> delegate;

    private DelegatingHandler(AsyncCompletionHandler<T> delegate) {
      this.delegate = delegate;
    }

    @Override
    public State onBodyPartReceived(HttpResponseBodyPart bodyPart) throws Exception {
      return delegate.onBodyPartReceived(bodyPart);
    }

    @Override
    public State onStatusReceived(HttpResponseStatus status) throws Exception {
      return delegate.onStatusReceived(status);
    }

    @Override
    public T onCompleted(Response response) throws Exception {
      return delegate.onCompleted(response);
    }

    @Override
    public void onThrowable(Throwable throwable) {
      delegate.onThrowable(throwable);
    }
  }
}
