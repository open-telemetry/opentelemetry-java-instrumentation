/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openai.core.http.AsyncStreamResponse;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TracingAsyncStreamedResponseTest {

  private static final ContextKey<String> CALLER_VALUE = ContextKey.named("caller-value");

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void handlersUseOperationCallerContext(boolean explicitExecutor) throws Exception {
    Context callerContext = Context.root().with(CALLER_VALUE, "caller");
    Context deliveryContext = Context.root().with(CALLER_VALUE, "delivery");
    TestResponse delegate = new TestResponse();
    AtomicBoolean ended = new AtomicBoolean();
    ChunkListener<String> listener =
        new ChunkListener<String>() {
          @Override
          public void onChunk(String chunk) {
            assertThat(Context.current()).isSameAs(deliveryContext);
          }

          @Override
          public void endSpan(Throwable error) {
            assertThat(Context.current()).isSameAs(deliveryContext);
            ended.set(true);
          }
        };
    TracingAsyncStreamedResponse<String> response =
        new TracingAsyncStreamedResponse<>(delegate, listener, callerContext);
    AsyncStreamResponse.Handler<String> handler =
        new AsyncStreamResponse.Handler<String>() {
          @Override
          public void onNext(String chunk) {
            assertThat(Context.current()).isSameAs(callerContext);
            assertThat(ended).isFalse();
          }

          @Override
          public void onComplete(Optional<Throwable> error) {
            assertThat(Context.current()).isSameAs(callerContext);
            assertThat(ended).isTrue();
          }
        };
    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      // Subscription may happen under a different context from the original operation.
      if (explicitExecutor) {
        assertThat(response.subscribe(handler, executor)).isSameAs(response);
        assertThat(delegate.executor).isSameAs(executor);
      } else {
        assertThat(response.subscribe(handler)).isSameAs(response);
        assertThat(delegate.executor).isNull();
      }
      CompletableFuture.runAsync(
              () -> {
                try (Scope ignored = deliveryContext.makeCurrent()) {
                  delegate.handler.onNext("chunk");
                  assertThat(Context.current()).isSameAs(deliveryContext);
                  delegate.handler.onComplete(Optional.empty());
                  assertThat(Context.current()).isSameAs(deliveryContext);
                }
              },
              explicitExecutor ? delegate.executor : executor)
          .get(10, SECONDS);
    } finally {
      executor.shutdownNow();
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void handlerFailureRestoresDeliveryContext(boolean completion) {
    Context callerContext = Context.root().with(CALLER_VALUE, "caller");
    Context deliveryContext = Context.root().with(CALLER_VALUE, "delivery");
    TestResponse delegate = new TestResponse();
    IllegalStateException failure = new IllegalStateException("handler failed");
    AtomicBoolean ended = new AtomicBoolean();
    ChunkListener<String> listener =
        new ChunkListener<String>() {
          @Override
          public void onChunk(String chunk) {}

          @Override
          public void endSpan(Throwable error) {
            ended.set(true);
          }
        };
    new TracingAsyncStreamedResponse<>(delegate, listener, callerContext)
        .subscribe(
            new AsyncStreamResponse.Handler<String>() {
              @Override
              public void onNext(String chunk) {
                assertThat(Context.current()).isSameAs(callerContext);
                throw failure;
              }

              @Override
              public void onComplete(Optional<Throwable> error) {
                assertThat(Context.current()).isSameAs(callerContext);
                throw failure;
              }
            });
    try (Scope ignored = deliveryContext.makeCurrent()) {
      if (completion) {
        assertThatThrownBy(() -> delegate.handler.onComplete(Optional.of(failure)))
            .isSameAs(failure);
      } else {
        assertThatThrownBy(() -> delegate.handler.onNext("chunk")).isSameAs(failure);
      }
      assertThat(Context.current()).isSameAs(deliveryContext);
    }
    assertThat(ended.get()).isEqualTo(completion);
  }

  private static final class TestResponse implements AsyncStreamResponse<String> {
    private Handler<? super String> handler;
    private Executor executor;

    @Override
    public AsyncStreamResponse<String> subscribe(Handler<? super String> handler) {
      this.handler = handler;
      return this;
    }

    @Override
    public AsyncStreamResponse<String> subscribe(
        Handler<? super String> handler, Executor executor) {
      this.handler = handler;
      this.executor = executor;
      return this;
    }

    @Override
    public CompletableFuture<Void> onCompleteFuture() {
      return new CompletableFuture<>();
    }

    @Override
    public void close() {}
  }
}
