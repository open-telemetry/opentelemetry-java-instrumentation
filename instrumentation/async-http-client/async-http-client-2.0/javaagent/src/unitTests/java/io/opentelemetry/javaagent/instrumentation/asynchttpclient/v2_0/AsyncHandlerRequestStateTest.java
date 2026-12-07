/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0;

import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.ASYNC_HANDLER_REQUEST_STATE;
import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.RESPONSE_FUTURE_REQUEST_CONTEXT;
import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.currentRequestState;
import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.instrumenter;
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
import io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.NettyRequestSenderInstrumentation.RememberNettyRequestAdvice;
import io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.NettyResponseFutureInstrumentation.LoadContentAdvice;
import java.util.concurrent.CancellationException;
import org.asynchttpclient.AsyncCompletionHandler;
import org.asynchttpclient.Request;
import org.asynchttpclient.RequestBuilder;
import org.asynchttpclient.Response;
import org.asynchttpclient.netty.NettyResponseFuture;
import org.junit.jupiter.api.Test;

class AsyncHandlerRequestStateTest {

  @Test
  @SuppressWarnings("unchecked")
  void suppressedSubmissionOnlyInheritsLiveMatchingState() {
    Request request = new RequestBuilder("GET").setUrl("http://localhost/").build();
    RequestContext outerRequest = new RequestContext(Context.root(), request);
    Context outerContext = instrumenter().start(Context.root(), outerRequest);
    outerRequest.setContext(outerContext);
    AsyncHandlerRequestState<RequestContext> outerState =
        new AsyncHandlerRequestState<>(outerRequest);
    AsyncCompletionHandler<Response> handler = mock(AsyncCompletionHandler.class);
    AsyncCompletionHandler<Response> otherHandler = mock(AsyncCompletionHandler.class);
    ASYNC_HANDLER_REQUEST_STATE.set(handler, outerState);
    AsyncHandlerRequestState<RequestContext> previous = currentRequestState().set(outerState);
    try (Scope ignored = outerContext.makeCurrent()) {
      assertThat(instrumenter().shouldStart(outerContext, outerRequest)).isFalse();
      ExecuteRequestState delegated = ExecuteRequestAdvice.onEnter(request, handler);
      try {
        assertThat(currentRequestState().get()).isSameAs(outerState);
      } finally {
        ExecuteRequestAdvice.onExit(delegated, null, null);
      }

      ExecuteRequestState nested = ExecuteRequestAdvice.onEnter(request, otherHandler);
      try {
        assertThat(currentRequestState().get()).isNull();
      } finally {
        ExecuteRequestAdvice.onExit(nested, null, null);
      }
      assertThat(currentRequestState().get()).isSameAs(outerState);

      outerState.take();
      ExecuteRequestState consumed = ExecuteRequestAdvice.onEnter(request, handler);
      try {
        assertThat(currentRequestState().get()).isNull();
      } finally {
        ExecuteRequestAdvice.onExit(consumed, null, null);
      }
      assertThat(currentRequestState().get()).isSameAs(outerState);
    } finally {
      currentRequestState().restore(previous);
      outerRequest.end(null, null);
    }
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
      RememberNettyRequestAdvice.rememberNettyRequest(null, future);
    } finally {
      currentRequestState().restore(previous);
    }
    AsyncHandlerRequestState<RequestContext> captured = LoadContentAdvice.onEnter(future);

    AsyncHandlerRequestState<RequestContext> newState = new AsyncHandlerRequestState<>(newRequest);
    ASYNC_HANDLER_REQUEST_STATE.set(handler, newState);
    LoadContentAdvice.onExit(future, captured, new CancellationException());
    LoadContentAdvice.onExit(future, captured, new CancellationException());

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
      RememberNettyRequestAdvice.rememberNettyRequest(null, discarded);
      RememberNettyRequestAdvice.rememberNettyRequest(null, published);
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
      RememberNettyRequestAdvice.rememberNettyRequest(published, published);
      RememberNettyRequestAdvice.rememberNettyRequest(unassociated, unassociated);
    } finally {
      currentRequestState().restore(previous);
    }
    assertThat(RESPONSE_FUTURE_REQUEST_CONTEXT.get(unassociated)).isNull();
    LoadContentAdvice.onExit(
        published, LoadContentAdvice.onEnter(published), new CancellationException());
    assertThat(RESPONSE_FUTURE_REQUEST_CONTEXT.get(published)).isSameAs(oldState);
    assertThat(newState.get()).isSameAs(newRequest);
    verify(newRequest, never()).endCancelledCompletion();
  }

  private static NettyResponseFuture<Response> newFuture(AsyncCompletionHandler<Response> handler) {
    return new NettyResponseFuture<>(mock(Request.class), handler, null, 0, null, null);
  }
}
