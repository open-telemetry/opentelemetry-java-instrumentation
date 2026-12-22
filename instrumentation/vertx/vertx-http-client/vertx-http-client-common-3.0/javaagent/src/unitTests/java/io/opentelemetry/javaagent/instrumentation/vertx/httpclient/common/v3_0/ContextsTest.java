/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.httpclient.common.v3_0;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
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
}
