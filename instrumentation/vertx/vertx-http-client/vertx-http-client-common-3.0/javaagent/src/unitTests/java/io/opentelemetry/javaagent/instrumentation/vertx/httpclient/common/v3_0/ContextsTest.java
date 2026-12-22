/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.httpclient.common.v3_0;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.vertx.core.Handler;
import io.vertx.core.http.HttpClientRequest;
import io.vertx.core.http.HttpClientResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ContextsTest {

  private static final ContextKey<String> KEY = ContextKey.named("test-context");

  @SuppressWarnings("unchecked")
  private final Instrumenter<HttpClientRequest, HttpClientResponse> instrumenter =
      mock(Instrumenter.class);

  private final HttpClientRequest request = mock(HttpClientRequest.class);

  @SuppressWarnings("unchecked")
  private final VirtualField<HttpClientRequest, Contexts> virtualField = mock(VirtualField.class);

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void exceptionHandlerCompletesIfNeededAndPreservesParentContext(boolean adviceEnded) {
    Context parent = Context.root().with(KEY, "parent");
    Context context = parent.with(KEY, "request");
    Contexts contexts = new Contexts(parent, context);
    when(virtualField.get(request)).thenReturn(contexts);
    IllegalStateException failure = new IllegalStateException("request failed");
    if (adviceEnded) {
      contexts.end(instrumenter, request, null, failure);
    }

    List<Context> callbackContexts = new ArrayList<>();
    Handler<Throwable> handler =
        ExceptionHandlerWrapper.wrap(
            instrumenter,
            request,
            virtualField,
            error -> {
              assertThat(error).isSameAs(failure);
              callbackContexts.add(Context.current());
            });
    Context callbackContext = Context.root().with(KEY, "callback-thread");
    try (Scope ignored = callbackContext.makeCurrent()) {
      handler.handle(failure);
      assertThat(Context.current()).isSameAs(callbackContext);
    }

    assertThat(callbackContexts).containsExactly(parent);
    verify(instrumenter).end(context, request, null, failure);
    verify(instrumenter, times(1)).end(any(), any(), any(), any());
  }

  @Test
  void sendFailureWhileCompletingResponseDoesNotEndAgain()
      throws ExecutionException, InterruptedException, TimeoutException {
    Context context = Context.root();
    Contexts contexts = new Contexts(context, context);
    HttpClientResponse response = mock(HttpClientResponse.class);
    IllegalStateException failure = new IllegalStateException("send failed");
    CountDownLatch completingResponse = new CountDownLatch(1);
    CountDownLatch sendFailed = new CountDownLatch(1);
    doAnswer(
            invocation -> {
              completingResponse.countDown();
              assertThat(sendFailed.await(10, SECONDS)).isTrue();
              return null;
            })
        .when(instrumenter)
        .end(context, request, response, null);

    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      Future<?> responseCompletion =
          executor.submit(() -> contexts.end(instrumenter, request, response, null));
      assertThat(completingResponse.await(10, SECONDS)).isTrue();
      contexts.end(instrumenter, request, null, failure);
      sendFailed.countDown();
      responseCompletion.get(10, SECONDS);
    } finally {
      sendFailed.countDown();
      executor.shutdownNow();
    }

    verify(instrumenter).end(context, request, response, null);
    verify(instrumenter, times(1)).end(any(), any(), any(), any());
  }
}
