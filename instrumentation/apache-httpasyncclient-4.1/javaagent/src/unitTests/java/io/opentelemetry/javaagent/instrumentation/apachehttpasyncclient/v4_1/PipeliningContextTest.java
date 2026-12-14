/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.apachehttpasyncclient.v4_1;

import static java.util.Arrays.asList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.instrumentation.apachehttpasyncclient.v4_1.ApacheHttpPipeliningClientInstrumentation.DelegatingRequestProducer;
import io.opentelemetry.javaagent.instrumentation.apachehttpasyncclient.v4_1.ApacheHttpPipeliningClientInstrumentation.DelegatingResponseConsumer;
import io.opentelemetry.javaagent.instrumentation.apachehttpasyncclient.v4_1.ApacheHttpPipeliningClientInstrumentation.PipeliningRequestState;
import java.util.List;
import org.apache.http.HttpRequest;
import org.apache.http.HttpResponse;
import org.apache.http.message.BasicHttpRequest;
import org.apache.http.nio.ContentDecoder;
import org.apache.http.nio.ContentEncoder;
import org.apache.http.nio.IOControl;
import org.apache.http.nio.protocol.HttpAsyncRequestProducer;
import org.apache.http.nio.protocol.HttpAsyncResponseConsumer;
import org.apache.http.protocol.BasicHttpContext;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.stubbing.Answer;

class PipeliningContextTest {
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void requestAndResponseHooksRestoreCallerContext(boolean customCallerContext) throws Throwable {
    ContextKey<String> key = ContextKey.named("callback-context");
    Context parent = customCallerContext ? Context.root().with(key, "caller") : Context.root();
    Context callbackContext = Context.root().with(key, "callback-thread");
    HttpRequest request = new BasicHttpRequest("POST", "/");
    HttpResponse response = mock(HttpResponse.class);
    ContentEncoder encoder = mock(ContentEncoder.class);
    ContentDecoder decoder = mock(ContentDecoder.class);
    IOControl ioControl = mock(IOControl.class);
    BasicHttpContext httpContext = new BasicHttpContext();
    IllegalStateException failure = new IllegalStateException("pipelining hook failed");

    for (boolean fail : new boolean[] {false, true}) {
      Answer<Object> answer =
          invocation -> {
            assertThat(Context.current()).isSameAs(parent);
            if (fail) {
              throw failure;
            }
            return invocation.getMethod().getName().equals("generateRequest") ? request : null;
          };
      HttpAsyncRequestProducer producer = mock(HttpAsyncRequestProducer.class, answer);
      HttpAsyncResponseConsumer<?> consumer = mock(HttpAsyncResponseConsumer.class, answer);
      PipeliningRequestState state = mock(PipeliningRequestState.class);
      DelegatingRequestProducer wrappedProducer =
          new DelegatingRequestProducer(parent, producer, state, httpContext);
      DelegatingResponseConsumer<?> wrappedConsumer =
          new DelegatingResponseConsumer<>(parent, consumer, state);
      List<ThrowingCallable> callbacks =
          asList(
              () -> assertThat(wrappedProducer.generateRequest()).isSameAs(request),
              () -> wrappedProducer.produceContent(encoder, ioControl),
              () -> wrappedConsumer.responseReceived(response),
              () -> wrappedConsumer.consumeContent(decoder, ioControl),
              () -> wrappedConsumer.responseCompleted(httpContext));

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
      verify(producer).generateRequest();
      verify(producer).produceContent(encoder, ioControl);
      verify(consumer).responseReceived(response);
      verify(consumer).consumeContent(decoder, ioControl);
      verify(consumer).responseCompleted(httpContext);
      verify(state, never()).end(any());

      try (Scope ignored = callbackContext.makeCurrent()) {
        if (fail) {
          assertThatThrownBy(() -> wrappedConsumer.failed(failure)).isSameAs(failure);
        } else {
          wrappedConsumer.failed(failure);
        }
        assertThat(Context.current()).isSameAs(callbackContext);
      }
      verify(consumer).failed(failure);
      verify(state).end(failure);
    }
  }
}
