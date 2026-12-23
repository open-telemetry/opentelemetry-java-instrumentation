/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.httpclient.common.v3_0;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.only;
import static org.mockito.Mockito.verify;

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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class HttpClientRequestStateTest {

  private static final ContextKey<String> KEY = ContextKey.named("test-context");
  private static final VirtualField<HttpClientRequest, HttpClientRequestState> REQUEST_STATE =
      VirtualField.find(HttpClientRequest.class, HttpClientRequestState.class);

  @SuppressWarnings("unchecked")
  private final Instrumenter<HttpClientRequest, HttpClientResponse> instrumenter =
      mock(Instrumenter.class);

  private final HttpClientRequest request = mock(HttpClientRequest.class);

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void exceptionHandlerCompletesIfNeededAndPreservesParentContext(boolean adviceEnded) {
    Context parent = Context.root().with(KEY, "parent");
    Context context = parent.with(KEY, "request");
    HttpClientRequestState requestState = new HttpClientRequestState(parent, context);
    REQUEST_STATE.set(request, requestState);
    IllegalStateException failure = new IllegalStateException("request failed");
    if (adviceEnded) {
      requestState.end(instrumenter, request, null, failure);
    }

    List<Context> callbackContexts = new ArrayList<>();
    Handler<Throwable> handler =
        ExceptionHandlerWrapper.wrap(
            instrumenter,
            request,
            REQUEST_STATE,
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
    verify(instrumenter, only()).end(context, request, null, failure);
  }
}
