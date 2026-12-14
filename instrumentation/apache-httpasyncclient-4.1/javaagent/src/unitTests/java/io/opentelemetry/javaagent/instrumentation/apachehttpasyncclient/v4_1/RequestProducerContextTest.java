/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.apachehttpasyncclient.v4_1;

import static java.util.Arrays.asList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.instrumentation.apachehttpasyncclient.v4_1.ApacheHttpAsyncClientInstrumentation.DelegatingRequestProducer;
import io.opentelemetry.javaagent.instrumentation.apachehttpasyncclient.v4_1.ApacheHttpAsyncClientInstrumentation.WrappedFutureCallback;
import java.io.IOException;
import java.util.List;
import org.apache.http.HttpHost;
import org.apache.http.HttpRequest;
import org.apache.http.message.BasicHttpRequest;
import org.apache.http.nio.ContentEncoder;
import org.apache.http.nio.IOControl;
import org.apache.http.nio.protocol.HttpAsyncRequestProducer;
import org.apache.http.protocol.BasicHttpContext;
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
    HttpRequest request = new BasicHttpRequest("POST", "/");
    ContentEncoder encoder = mock(ContentEncoder.class);
    IOControl ioControl = mock(IOControl.class);
    IOException failure = new IOException("request production failed");

    for (boolean fail : new boolean[] {false, true}) {
      HttpAsyncRequestProducer delegate =
          mock(
              HttpAsyncRequestProducer.class,
              invocation -> {
                assertThat(Context.current()).isSameAs(parent);
                if (invocation.getMethod().getName().equals("getTarget")) {
                  return new HttpHost("localhost");
                }
                if (fail) {
                  throw failure;
                }
                return invocation.getMethod().getName().equals("generateRequest") ? request : null;
              });
      DelegatingRequestProducer wrapper =
          new DelegatingRequestProducer(
              parent, delegate, new WrappedFutureCallback<>(parent, new BasicHttpContext(), null));
      List<ThrowingCallable> callbacks =
          asList(
              () -> assertThat(wrapper.generateRequest()).isSameAs(request),
              () -> wrapper.produceContent(encoder, ioControl));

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
      verify(delegate).generateRequest();
      verify(delegate).produceContent(encoder, ioControl);
    }
  }
}
