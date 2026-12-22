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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
  @ValueSource(booleans = {false, true})
  void exceptionHandlerSharesCompletionAndPreservesParentContext(boolean responseFirst) {
    Context parent = Context.root().with(KEY, "parent");
    Context context = parent.with(KEY, "request");
    Contexts contexts = new Contexts(parent, context);
    when(virtualField.get(request)).thenReturn(contexts);
    IllegalStateException failure = new IllegalStateException("request failed");
    HttpClientResponse response = responseFirst ? mock(HttpClientResponse.class) : null;
    contexts.end(instrumenter, request, response, responseFirst ? null : failure);

    Handler<Throwable> handler =
        ExceptionHandlerWrapper.wrap(
            instrumenter,
            request,
            virtualField,
            error -> {
              assertThat(error).isSameAs(failure);
              assertThat(Context.current()).isSameAs(parent);
            });
    Context callbackContext = Context.root().with(KEY, "callback-thread");
    try (Scope ignored = callbackContext.makeCurrent()) {
      handler.handle(failure);
      assertThat(Context.current()).isSameAs(callbackContext);
    }
    contexts.end(instrumenter, request, null, failure);

    verify(instrumenter).end(context, request, response, responseFirst ? null : failure);
    verify(instrumenter, times(1)).end(any(), any(), any(), any());
    assertThat(contexts.context).isSameAs(context);
    assertThat(contexts.parentContext).isSameAs(parent);
  }

  @Test
  void exceptionHandlerCanCompleteWithoutExceptionAdvice() {
    Context context = Context.root();
    Contexts contexts = new Contexts(context, context);
    when(virtualField.get(request)).thenReturn(contexts);
    IllegalStateException failure = new IllegalStateException("request failed");

    ExceptionHandlerWrapper.wrap(instrumenter, request, virtualField, error -> {}).handle(failure);

    verify(instrumenter).end(context, request, null, failure);
  }

  @Test
  void claimsCompletionBeforeCallingInstrumenter() {
    Context context = Context.root();
    Contexts contexts = new Contexts(context, context);
    IllegalStateException failure = new IllegalStateException("request failed");
    doAnswer(
            invocation -> {
              contexts.end(instrumenter, request, null, failure);
              return null;
            })
        .when(instrumenter)
        .end(context, request, null, failure);

    contexts.end(instrumenter, request, null, failure);

    verify(instrumenter).end(context, request, null, failure);
  }

  @Test
  void concurrentResponseAndSendFailureCompleteOnce() throws Exception {
    Contexts contexts = new Contexts(Context.root(), Context.root());
    HttpClientResponse response = mock(HttpClientResponse.class);
    IllegalStateException failure = new IllegalStateException("send failed");
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      Future<?> responseCompletion =
          executor.submit(
              () -> {
                assertThat(start.await(10, SECONDS)).isTrue();
                contexts.end(instrumenter, request, response, null);
                return null;
              });
      Future<?> sendFailure =
          executor.submit(
              () -> {
                assertThat(start.await(10, SECONDS)).isTrue();
                contexts.end(instrumenter, request, null, failure);
                return null;
              });
      start.countDown();
      responseCompletion.get(10, SECONDS);
      sendFailure.get(10, SECONDS);
    } finally {
      executor.shutdownNow();
    }

    verify(instrumenter, times(1)).end(any(), any(), any(), any());
  }
}
