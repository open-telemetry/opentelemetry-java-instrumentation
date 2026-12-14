/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.apachehttpclient.v5_0;

import static java.util.Arrays.asList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.instrumentation.apachehttpclient.v5_0.ApacheHttpAsyncClientInstrumentation.DelegatingRequestProducer;
import io.opentelemetry.javaagent.instrumentation.apachehttpclient.v5_0.ApacheHttpAsyncClientInstrumentation.WrappedFutureCallback;
import java.io.IOException;
import java.util.List;
import org.apache.hc.core5.http.nio.AsyncRequestProducer;
import org.apache.hc.core5.http.nio.DataStreamChannel;
import org.apache.hc.core5.http.nio.RequestChannel;
import org.apache.hc.core5.http.protocol.BasicHttpContext;
import org.apache.hc.core5.http.protocol.HttpContext;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RequestProducerContextTest {
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void requestHooksRestoreCallerContext(boolean customCallerContext) throws Throwable {
    ContextKey<String> key = ContextKey.named("callback-context");
    Context parent = customCallerContext ? Context.root().with(key, "caller") : Context.root();
    Context callbackContext = Context.root().with(key, "callback-thread");
    HttpContext httpContext = new BasicHttpContext();
    RequestChannel requestChannel = mock(RequestChannel.class);
    DataStreamChannel streamChannel = mock(DataStreamChannel.class);
    IOException failure = new IOException("request production failed");

    for (boolean fail : new boolean[] {false, true}) {
      AsyncRequestProducer delegate =
          mock(
              AsyncRequestProducer.class,
              invocation -> {
                assertThat(Context.current()).isSameAs(parent);
                if (fail) {
                  throw failure;
                }
                return null;
              });
      DelegatingRequestProducer wrapper =
          new DelegatingRequestProducer(
              parent, delegate, new WrappedFutureCallback<>(parent, httpContext, null));
      List<ThrowingCallable> callbacks =
          asList(
              () -> wrapper.sendRequest(requestChannel, httpContext),
              () -> wrapper.produce(streamChannel));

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
      verify(delegate).sendRequest(any(), same(httpContext));
      verify(delegate).produce(streamChannel);
    }
  }
}
