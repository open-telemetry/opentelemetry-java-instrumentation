/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.openai.core.http.AsyncStreamResponse;
import com.openai.core.http.StreamResponse;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TracingStreamedResponseTest {

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void throwingAsyncCallbackRestoresDeliveryContext(boolean completion) {
    ContextKey<String> key = ContextKey.named("stream-caller");
    Context caller = Context.root().with(key, "caller");
    Context delivery = Context.root().with(key, "delivery");
    AtomicReference<AsyncStreamResponse.Handler<? super String>> subscribed =
        new AtomicReference<>();
    AsyncStreamResponse<String> delegate =
        new AsyncStreamResponse<String>() {
          @Override
          public AsyncStreamResponse<String> subscribe(Handler<? super String> handler) {
            subscribed.set(handler);
            return this;
          }

          @Override
          public AsyncStreamResponse<String> subscribe(
              Handler<? super String> handler, Executor executor) {
            return subscribe(handler);
          }

          @Override
          public CompletableFuture<Void> onCompleteFuture() {
            return new CompletableFuture<>();
          }

          @Override
          public void close() {}
        };
    ChunkListener<String> listener =
        new ChunkListener<String>() {
          @Override
          public void onChunk(String chunk) {}

          @Override
          public void endSpan(Throwable error) {}
        };
    IllegalStateException failure = new IllegalStateException("handler failed");
    new TracingAsyncStreamedResponse<>(delegate, listener, caller)
        .subscribe(
            new AsyncStreamResponse.Handler<String>() {
              @Override
              public void onNext(String chunk) {
                assertThat(Context.current()).isSameAs(caller);
                throw failure;
              }

              @Override
              public void onComplete(Optional<Throwable> error) {
                assertThat(Context.current()).isSameAs(caller);
                throw failure;
              }
            });
    try (Scope ignored = delivery.makeCurrent()) {
      if (completion) {
        assertThatThrownBy(() -> subscribed.get().onComplete(Optional.empty())).isSameAs(failure);
      } else {
        assertThatThrownBy(() -> subscribed.get().onNext("chunk")).isSameAs(failure);
      }
      assertThat(Context.current()).isSameAs(delivery);
    }
  }

  @Test
  void closesDelegateWhenEndingSpanFails() {
    AtomicBoolean closed = new AtomicBoolean();
    StreamResponse<String> delegate =
        new StreamResponse<String>() {
          @Override
          public Stream<String> stream() {
            return Stream.empty();
          }

          @Override
          public void close() {
            closed.set(true);
          }
        };

    TracingStreamedResponse<String> response =
        new TracingStreamedResponse<>(delegate, new FailingListener());

    assertThatThrownBy(response::close).isInstanceOf(IllegalStateException.class);
    assertThat(closed).isTrue();
  }

  @Test
  void closesAsyncDelegateWhenEndingSpanFails() {
    AtomicBoolean closed = new AtomicBoolean();
    AsyncStreamResponse<String> delegate =
        new AsyncStreamResponse<String>() {
          @Override
          public AsyncStreamResponse<String> subscribe(Handler<? super String> handler) {
            return this;
          }

          @Override
          public AsyncStreamResponse<String> subscribe(
              Handler<? super String> handler, Executor executor) {
            return this;
          }

          @Override
          public CompletableFuture<Void> onCompleteFuture() {
            return new CompletableFuture<>();
          }

          @Override
          public void close() {
            closed.set(true);
          }
        };

    TracingAsyncStreamedResponse<String> response =
        new TracingAsyncStreamedResponse<>(delegate, new FailingListener(), Context.current());

    assertThatThrownBy(response::close).isInstanceOf(IllegalStateException.class);
    assertThat(closed).isTrue();
  }

  @Test
  void closesDelegateWhenEndingSpanSucceeds() {
    AtomicBoolean closed = new AtomicBoolean();
    StreamResponse<String> delegate =
        new StreamResponse<String>() {
          @Override
          public Stream<String> stream() {
            return Stream.empty();
          }

          @Override
          public void close() {
            closed.set(true);
          }
        };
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

    new TracingStreamedResponse<>(delegate, listener).close();

    assertThat(ended).isTrue();
    assertThat(closed).isTrue();
  }

  private static final class FailingListener implements ChunkListener<String> {
    @Override
    public void onChunk(String chunk) {}

    @Override
    public void endSpan(Throwable error) {
      throw new IllegalStateException("ending the span failed");
    }
  }
}
