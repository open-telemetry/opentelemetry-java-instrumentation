/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.playws.v1_0;

import static java.util.Arrays.asList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import java.io.IOException;
import java.util.List;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import play.shaded.ahc.io.netty.handler.codec.http.DefaultHttpHeaders;
import play.shaded.ahc.org.asynchttpclient.AsyncHandler;
import play.shaded.ahc.org.asynchttpclient.HttpResponseBodyPart;
import play.shaded.ahc.org.asynchttpclient.HttpResponseHeaders;
import play.shaded.ahc.org.asynchttpclient.HttpResponseStatus;
import play.shaded.ahc.org.asynchttpclient.Request;

class AsyncHandlerWrapperTest {
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void responseCallbacksRestoreCallerContext(boolean customCallerContext) throws Throwable {
    ContextKey<String> key = ContextKey.named("callback-context");
    Context parent = customCallerContext ? Context.root().with(key, "caller") : Context.root();
    Context callbackContext = Context.root().with(key, "callback-thread");
    IOException failure = new IOException("callback failed");

    for (boolean fail : new boolean[] {false, true}) {
      AsyncHandler<?> delegate =
          mock(
              AsyncHandler.class,
              invocation -> {
                assertThat(Context.current()).isSameAs(parent);
                if (fail) {
                  throw failure;
                }
                return AsyncHandler.State.CONTINUE;
              });
      AsyncHandlerWrapper<?> wrapper =
          new AsyncHandlerWrapper<>(delegate, mock(Request.class), Context.root(), parent);
      HttpResponseHeaders headers = mock(HttpResponseHeaders.class);
      when(headers.getHeaders()).thenReturn(new DefaultHttpHeaders());
      List<ThrowingCallable> callbacks =
          asList(
              () ->
                  assertThat(wrapper.onStatusReceived(mock(HttpResponseStatus.class)))
                      .isEqualTo(AsyncHandler.State.CONTINUE),
              () ->
                  assertThat(wrapper.onHeadersReceived(headers))
                      .isEqualTo(AsyncHandler.State.CONTINUE),
              () ->
                  assertThat(wrapper.onBodyPartReceived(mock(HttpResponseBodyPart.class)))
                      .isEqualTo(AsyncHandler.State.CONTINUE));

      try (Scope ignored = callbackContext.makeCurrent()) {
        for (ThrowingCallable callback : callbacks) {
          if (fail) {
            assertThatThrownBy(callback).isSameAs(failure);
          } else {
            callback.call();
          }
          assertThat(Context.current()).isSameAs(callbackContext);
        }
      }
    }
  }
}
