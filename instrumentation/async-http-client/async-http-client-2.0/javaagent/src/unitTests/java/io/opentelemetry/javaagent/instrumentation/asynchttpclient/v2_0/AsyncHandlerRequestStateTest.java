/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0;

import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.ASYNC_HANDLER_REQUEST_STATE;
import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.LISTENABLE_FUTURE_REQUEST_STATE;
import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.RESPONSE_FUTURE_REQUEST_CONTEXT;
import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.currentRequestState;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncCompletionHandlerInstrumentation.OnCompletedAdvice;
import io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientInstrumentation.ExecuteRequestAdvice;
import io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientInstrumentation.ExecuteRequestAdvice.ExecuteRequestState;
import io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.ListenableFutureInstrumentation.ToCompletableFutureAdvice;
import io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.NettyRequestSenderInstrumentation.RememberNettyRequestAdvice;
import io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.NettyResponseFutureInstrumentation.LoadContentAdvice;
import io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.NettyResponseFutureInstrumentation.WrapFutureAdvice;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import org.asynchttpclient.AsyncCompletionHandler;
import org.asynchttpclient.ListenableFuture;
import org.asynchttpclient.Request;
import org.asynchttpclient.RequestBuilder;
import org.asynchttpclient.Response;
import org.asynchttpclient.netty.NettyResponseFuture;
import org.junit.jupiter.api.Test;

class AsyncHandlerRequestStateTest {

  @Test
  @SuppressWarnings("unchecked")
  void suppressedSubmissionDoesNotInheritStateFromAnUnrelatedReturnedFuture() {
    Request request = new RequestBuilder("GET").setUrl("http://localhost/").build();
    AsyncCompletionHandler<Response> handler = mock(AsyncCompletionHandler.class);
    AsyncCompletionHandler<Response> otherHandler = mock(AsyncCompletionHandler.class);
    try (Scope ignored = Context.root().makeCurrent()) {
      ExecuteRequestState outer = ExecuteRequestAdvice.onEnter(request, handler);
      AsyncHandlerRequestState<RequestContext> outerState = currentRequestState().get();
      NettyResponseFuture<Response> unrelatedFuture = newFuture(otherHandler);
      NettyResponseFuture<Response> returnedFuture = newFuture(handler);
      try {
        assertThat(outerState).isNotNull();
        assertThat(ASYNC_HANDLER_REQUEST_STATE.get(handler)).isSameAs(outerState);

        ExecuteRequestState nested = ExecuteRequestAdvice.onEnter(request, otherHandler);
        try {
          assertThat(currentRequestState().get()).isNull();
        } finally {
          ExecuteRequestAdvice.onExit(nested, unrelatedFuture, null);
        }
        assertThat(RESPONSE_FUTURE_REQUEST_CONTEXT.get(unrelatedFuture)).isNull();

        assertThat(currentRequestState().get()).isSameAs(outerState);
      } finally {
        ExecuteRequestAdvice.onExit(outer, returnedFuture, null);
      }
      assertThat(RESPONSE_FUTURE_REQUEST_CONTEXT.get(returnedFuture)).isSameAs(outerState);
      outerState.take().end(null, null);
    }
    assertThat(currentRequestState().get()).isNull();
  }

  @Test
  @SuppressWarnings("unchecked")
  void returnedFutureDoesNotReviveConsumedState() {
    Request request = new RequestBuilder("GET").setUrl("http://localhost/").build();
    AsyncCompletionHandler<Response> handler = mock(AsyncCompletionHandler.class);
    try (Scope ignored = Context.root().makeCurrent()) {
      ExecuteRequestState outer = ExecuteRequestAdvice.onEnter(request, handler);
      NettyResponseFuture<Response> returnedFuture = newFuture(handler);
      try {
        currentRequestState().get().take().end(null, null);
        assertThat(currentRequestState().get()).isNotNull();
      } finally {
        ExecuteRequestAdvice.onExit(outer, returnedFuture, null);
      }
      assertThat(RESPONSE_FUTURE_REQUEST_CONTEXT.get(returnedFuture)).isNull();
    }
    assertThat(currentRequestState().get()).isNull();
  }

  @Test
  @SuppressWarnings("unchecked")
  void cancelledOldFutureDoesNotConsumeReplacement() {
    AsyncCompletionHandler<Response> handler = mock(AsyncCompletionHandler.class);
    NettyResponseFuture<Response> future = newFuture(handler);
    RequestContext oldRequest = mock(RequestContext.class);
    RequestContext newRequest = mock(RequestContext.class);
    when(newRequest.getParentContext()).thenReturn(Context.root());
    AsyncHandlerRequestState<RequestContext> oldState = new AsyncHandlerRequestState<>(oldRequest);
    ASYNC_HANDLER_REQUEST_STATE.set(handler, oldState);
    AsyncHandlerRequestState<RequestContext> previous = currentRequestState().set(oldState);
    try {
      RememberNettyRequestAdvice.rememberNettyRequest(handler, null, future);
    } finally {
      currentRequestState().restore(previous);
    }
    AsyncHandlerRequestState<RequestContext> newState = new AsyncHandlerRequestState<>(newRequest);
    ASYNC_HANDLER_REQUEST_STATE.set(handler, newState);
    LoadContentAdvice.onExit(future, new CancellationException());
    LoadContentAdvice.onExit(future, new CancellationException());

    verify(oldRequest, times(1)).endCancelledCompletion();
    verify(newRequest, never()).endCancelledCompletion();
    assertThat(oldState.get()).isNull();
    assertThat(ASYNC_HANDLER_REQUEST_STATE.get(handler)).isSameAs(newState);
    Response response = mock(Response.class);
    try (Scope ignored = OnCompletedAdvice.onEnter(handler, response)) {
      verify(newRequest).end(response, null);
    }
    assertThat(newState.get()).isNull();
  }

  @Test
  @SuppressWarnings("unchecked")
  void terminalHandlerReleasesAllInitialCandidatesAndRetryCannotRebind() {
    AsyncCompletionHandler<Response> handler = mock(AsyncCompletionHandler.class);
    NettyResponseFuture<Response> discarded = newFuture(handler);
    NettyResponseFuture<Response> published = newFuture(handler);
    RequestContext oldRequest = mock(RequestContext.class);
    when(oldRequest.getParentContext()).thenReturn(Context.root());
    AsyncHandlerRequestState<RequestContext> oldState = new AsyncHandlerRequestState<>(oldRequest);
    ASYNC_HANDLER_REQUEST_STATE.set(handler, oldState);
    AsyncHandlerRequestState<RequestContext> previous = currentRequestState().set(oldState);
    try {
      RememberNettyRequestAdvice.rememberNettyRequest(handler, null, discarded);
      RememberNettyRequestAdvice.rememberNettyRequest(handler, null, published);
    } finally {
      currentRequestState().restore(previous);
    }
    assertThat(RESPONSE_FUTURE_REQUEST_CONTEXT.get(discarded)).isSameAs(oldState);
    assertThat(RESPONSE_FUTURE_REQUEST_CONTEXT.get(published)).isSameAs(oldState);

    Response response = mock(Response.class);
    try (Scope ignored = OnCompletedAdvice.onEnter(handler, response)) {
      verify(oldRequest).end(response, null);
    }
    assertThat(RESPONSE_FUTURE_REQUEST_CONTEXT.get(discarded).get()).isNull();
    assertThat(RESPONSE_FUTURE_REQUEST_CONTEXT.get(published).get()).isNull();

    RequestContext newRequest = mock(RequestContext.class);
    AsyncHandlerRequestState<RequestContext> newState = new AsyncHandlerRequestState<>(newRequest);
    ASYNC_HANDLER_REQUEST_STATE.set(handler, newState);
    NettyResponseFuture<Response> unassociated = newFuture(handler);
    previous = currentRequestState().set(newState);
    try {
      RememberNettyRequestAdvice.rememberNettyRequest(handler, published, published);
      RememberNettyRequestAdvice.rememberNettyRequest(handler, unassociated, unassociated);
    } finally {
      currentRequestState().restore(previous);
    }
    assertThat(RESPONSE_FUTURE_REQUEST_CONTEXT.get(unassociated).get()).isNull();
    LoadContentAdvice.onExit(published, new CancellationException());
    assertThat(RESPONSE_FUTURE_REQUEST_CONTEXT.get(published)).isSameAs(oldState);
    assertThat(newState.get()).isSameAs(newRequest);
    verify(newRequest, never()).endCancelledCompletion();
  }

  @Test
  @SuppressWarnings("unchecked")
  void cachedConversionAttachesBeforeTerminalExitAndCannotRebindReplay() {
    AsyncCompletionHandler<Response> handler = mock(AsyncCompletionHandler.class);
    NettyResponseFuture<Response> nativeFuture = newFuture(handler);
    ListenableFuture<Response> wrapper = mock(ListenableFuture.class);
    CompletableFuture<?> stage = WrapFutureAdvice.onExit(nativeFuture, new CompletableFuture<>());
    RequestContext request = mock(RequestContext.class);
    AsyncHandlerRequestState<RequestContext> state = new AsyncHandlerRequestState<>(request);
    LISTENABLE_FUTURE_REQUEST_STATE.set(wrapper, state);

    // Terminal entry may precede the wrapper's conversion.
    ToCompletableFutureAdvice.onExit(wrapper, stage, null);
    LoadContentAdvice.onExit(nativeFuture, new CancellationException());
    LoadContentAdvice.onExit(nativeFuture, new CancellationException());
    verify(request, times(1)).endCancelledCompletion();

    NettyResponseFuture<Response> replay = newFuture(handler);
    RememberNettyRequestAdvice.rememberNettyRequest(handler, replay, replay);
    CompletableFuture<?> replayStage = WrapFutureAdvice.onExit(replay, new CompletableFuture<>());
    RequestContext replacement = mock(RequestContext.class);
    LISTENABLE_FUTURE_REQUEST_STATE.set(wrapper, new AsyncHandlerRequestState<>(replacement));
    ToCompletableFutureAdvice.onExit(wrapper, replayStage, null);
    LoadContentAdvice.onExit(replay, new CancellationException());
    verify(replacement, never()).endCancelledCompletion();
  }

  private static NettyResponseFuture<Response> newFuture(AsyncCompletionHandler<Response> handler) {
    return new NettyResponseFuture<>(mock(Request.class), handler, null, 0, null, null);
  }
}
