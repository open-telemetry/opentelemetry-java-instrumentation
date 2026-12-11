/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.playws.v2_0;

import static java.util.Arrays.asList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import java.util.List;
import java.util.concurrent.Callable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.stubbing.Answer;
import play.shaded.ahc.io.netty.handler.codec.http.HttpHeaders;
import play.shaded.ahc.org.asynchttpclient.AsyncHandler;
import play.shaded.ahc.org.asynchttpclient.HttpResponseBodyPart;
import play.shaded.ahc.org.asynchttpclient.HttpResponseStatus;
import play.shaded.ahc.org.asynchttpclient.Request;

class AsyncHandlerWrapperTest {
  private static final ContextKey<String> CALLER_VALUE = ContextKey.named("caller-value");

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void responseCallbacksRestoreCallerContext(boolean fail) throws Exception {
    Context callerContext = Context.root().with(CALLER_VALUE, "caller");
    Context deliveryContext = Context.root().with(CALLER_VALUE, "delivery");
    AsyncHandler<?> delegate = mock(AsyncHandler.class);
    HttpResponseStatus status = mock(HttpResponseStatus.class);
    HttpHeaders headers = mock(HttpHeaders.class);
    HttpResponseBodyPart body = mock(HttpResponseBodyPart.class);
    IllegalStateException failure = new IllegalStateException("handler failed");
    Answer<AsyncHandler.State> answer =
        invocation -> {
          assertThat(Context.current()).isSameAs(callerContext);
          if (fail) {
            throw failure;
          }
          return AsyncHandler.State.ABORT;
        };
    when(delegate.onStatusReceived(status)).thenAnswer(answer);
    when(delegate.onHeadersReceived(headers)).thenAnswer(answer);
    when(delegate.onBodyPartReceived(body)).thenAnswer(answer);
    when(delegate.onTrailingHeadersReceived(headers)).thenAnswer(answer);
    AsyncHandlerWrapper<?> wrapper =
        new AsyncHandlerWrapper<>(delegate, mock(Request.class), Context.root(), callerContext);
    List<Callable<AsyncHandler.State>> callbacks =
        asList(
            () -> wrapper.onStatusReceived(status),
            () -> wrapper.onHeadersReceived(headers),
            () -> wrapper.onBodyPartReceived(body),
            () -> wrapper.onTrailingHeadersReceived(headers));

    try (Scope ignored = deliveryContext.makeCurrent()) {
      for (Callable<AsyncHandler.State> callback : callbacks) {
        if (fail) {
          assertThatThrownBy(callback::call).isSameAs(failure);
        } else {
          assertThat(callback.call()).isEqualTo(AsyncHandler.State.ABORT);
        }
        assertThat(Context.current()).isSameAs(deliveryContext);
      }
    }
  }
}
