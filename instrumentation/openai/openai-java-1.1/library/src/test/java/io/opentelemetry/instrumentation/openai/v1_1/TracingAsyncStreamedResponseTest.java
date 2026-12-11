/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import static java.util.Collections.emptyList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.openai.core.http.AsyncStreamResponse;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionChunk;
import com.openai.models.chat.completions.ChatCompletionCreateParams;
import com.openai.models.responses.ResponseCreateParams;
import com.openai.models.responses.ResponseStreamEvent;
import com.openai.services.async.ResponseServiceAsync;
import com.openai.services.async.chat.ChatCompletionServiceAsync;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@SuppressWarnings("unchecked")
class TracingAsyncStreamedResponseTest {

  private static final ContextKey<String> VALUE = ContextKey.named("stream-test-value");

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void callbacksUseCallerContext(boolean explicitExecutor) {
    Context caller = Context.root().with(VALUE, "caller");
    Context delivery = Context.root().with(VALUE, "delivery");
    TestResponse<String> delegate = new TestResponse<>();
    List<String> calls = new ArrayList<>();
    IllegalStateException failure = new IllegalStateException("stream failed");
    ChunkListener<String> listener =
        new ChunkListener<String>() {
          @Override
          public void onChunk(String chunk) {
            assertThat(Context.current()).isSameAs(delivery);
            calls.add("chunk:" + chunk);
          }

          @Override
          public void endSpan(Throwable error) {
            assertThat(Context.current()).isSameAs(delivery);
            assertThat(error).isSameAs(failure);
            calls.add("end");
          }
        };
    TracingAsyncStreamedResponse<String> response =
        new TracingAsyncStreamedResponse<>(delegate, listener, caller);
    AsyncStreamResponse.Handler<String> handler =
        new AsyncStreamResponse.Handler<String>() {
          @Override
          public void onNext(String chunk) {
            assertThat(Context.current()).isSameAs(caller);
            calls.add("next:" + chunk);
          }

          @Override
          public void onComplete(Optional<Throwable> error) {
            assertThat(Context.current()).isSameAs(caller);
            assertThat(error).containsSame(failure);
            calls.add("complete");
          }
        };
    Executor executor = Runnable::run;
    if (explicitExecutor) {
      assertThat(response.subscribe(handler, executor)).isSameAs(response);
      assertThat(delegate.executor).isSameAs(executor);
    } else {
      assertThat(response.subscribe(handler)).isSameAs(response);
      assertThat(delegate.executor).isNull();
    }
    assertThat(response.onCompleteFuture()).isSameAs(delegate.future);
    try (Scope ignored = delivery.makeCurrent()) {
      delegate.handler.onNext("one");
      assertThat(Context.current()).isSameAs(delivery);
      delegate.handler.onComplete(Optional.of(failure));
      assertThat(Context.current()).isSameAs(delivery);
    }
    assertThat(calls).containsExactly("chunk:one", "next:one", "end", "complete");
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void handlerFailureRestoresDeliveryContext(boolean completion) {
    Context caller = Context.root().with(VALUE, "caller");
    Context delivery = Context.root().with(VALUE, "delivery");
    TestResponse<String> delegate = new TestResponse<>();
    IllegalStateException failure = new IllegalStateException("handler failed");
    List<String> calls = new ArrayList<>();
    ChunkListener<String> listener =
        new ChunkListener<String>() {
          @Override
          public void onChunk(String chunk) {
            calls.add("chunk");
          }

          @Override
          public void endSpan(Throwable error) {
            calls.add("end");
          }
        };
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
        assertThatThrownBy(() -> delegate.handler.onComplete(Optional.of(failure)))
            .isSameAs(failure);
      } else {
        assertThatThrownBy(() -> delegate.handler.onNext("chunk")).isSameAs(failure);
      }
      assertThat(Context.current()).isSameAs(delivery);
    }
    assertThat(calls).containsExactly(completion ? "end" : "chunk");
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void chatServiceCapturesCallerContext(boolean startSpan) {
    Context caller = Context.root().with(VALUE, "caller");
    TestResponse<ChatCompletionChunk> delegateResponse = new TestResponse<>();
    ChatCompletionServiceAsync delegate = mock(ChatCompletionServiceAsync.class);
    when(delegate.createStreaming(any(ChatCompletionCreateParams.class), any()))
        .thenReturn(delegateResponse);
    Instrumenter<ChatCompletionRequest, ChatCompletion> instrumenter = mock(Instrumenter.class);
    when(instrumenter.shouldStart(any(), any())).thenReturn(startSpan);
    if (startSpan) {
      when(instrumenter.start(any(), any())).thenReturn(caller.with(VALUE, "operation"));
    }
    ChatCompletionServiceAsync service =
        new InstrumentedChatCompletionServiceAsync(
                delegate, instrumenter, OpenTelemetry.noop().getLogsBridge().get("test"), false)
            .createProxy();
    AsyncStreamResponse<ChatCompletionChunk> response;
    try (Scope ignored = caller.makeCurrent()) {
      response =
          service.createStreaming(
              ChatCompletionCreateParams.builder().model("test").messages(emptyList()).build());
    }
    assertCallbackContext(response, delegateResponse, caller);
  }

  @Test
  void responseServiceCapturesCallerContext() {
    Context caller = Context.root().with(VALUE, "caller");
    TestResponse<ResponseStreamEvent> delegateResponse = new TestResponse<>();
    ResponseServiceAsync delegate = mock(ResponseServiceAsync.class);
    when(delegate.createStreaming(any(ResponseCreateParams.class), any()))
        .thenReturn(delegateResponse);
    Instrumenter<ResponseCreateRequest, OpenAiResponse> instrumenter = mock(Instrumenter.class);
    when(instrumenter.shouldStart(any(), any())).thenReturn(true);
    when(instrumenter.start(any(), any())).thenReturn(caller.with(VALUE, "operation"));
    ResponseServiceAsync service =
        new InstrumentedResponseServiceAsync(delegate, instrumenter).createProxy();
    AsyncStreamResponse<ResponseStreamEvent> response;
    try (Scope ignored = caller.makeCurrent()) {
      response =
          service.createStreaming(
              ResponseCreateParams.builder().input("hello").model("test").build());
    }
    assertCallbackContext(response, delegateResponse, caller);
  }

  private static <T> void assertCallbackContext(
      AsyncStreamResponse<T> response, TestResponse<T> delegate, Context caller) {
    List<Context> observed = new ArrayList<>();
    response.subscribe(
        new AsyncStreamResponse.Handler<T>() {
          @Override
          public void onNext(T chunk) {}

          @Override
          public void onComplete(Optional<Throwable> error) {
            observed.add(Context.current());
          }
        });
    Context delivery = Context.root().with(VALUE, "delivery");
    try (Scope ignored = delivery.makeCurrent()) {
      delegate.handler.onComplete(Optional.empty());
      assertThat(Context.current()).isSameAs(delivery);
    }
    assertThat(observed).containsExactly(caller);
  }

  private static final class TestResponse<T> implements AsyncStreamResponse<T> {
    private Handler<? super T> handler;
    private Executor executor;
    private final CompletableFuture<Void> future = new CompletableFuture<>();

    @Override
    public AsyncStreamResponse<T> subscribe(Handler<? super T> handler) {
      this.handler = handler;
      return this;
    }

    @Override
    public AsyncStreamResponse<T> subscribe(Handler<? super T> handler, Executor executor) {
      this.handler = handler;
      this.executor = executor;
      return this;
    }

    @Override
    public CompletableFuture<Void> onCompleteFuture() {
      return future;
    }

    @Override
    public void close() {}
  }
}
