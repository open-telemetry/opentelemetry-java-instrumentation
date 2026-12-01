/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jetty.v12_0;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import java.util.function.Consumer;
import java.util.function.Function;
import org.eclipse.jetty.server.HttpStream;
import org.eclipse.jetty.server.Request;
import org.eclipse.jetty.server.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class Jetty12HelperTest {
  @Mock private Instrumenter<Request, Response> instrumenter;
  @Mock private Request request;
  @Mock private Response response;
  @Captor private ArgumentCaptor<Consumer<Throwable>> failureListener;
  @Captor private ArgumentCaptor<Function<HttpStream, HttpStream>> streamWrapper;

  private Jetty12Helper helper;

  @BeforeEach
  void setUp() {
    helper = new Jetty12Helper(instrumenter);
    when(instrumenter.start(Context.root(), request)).thenReturn(Context.root());
  }

  @Test
  void endsOperationWhenFailureListenerRegistrationFails() {
    RuntimeException failure = new IllegalStateException("listener registration failed");
    doThrow(failure).when(request).addFailureListener(any());

    assertThatThrownBy(() -> helper.start(Context.root(), request, response)).isSameAs(failure);

    verify(instrumenter).end(any(), eq(request), eq(response), eq(failure));
    verify(request, never()).addHttpStreamWrapper(any());
  }

  @Test
  void endsOperationOnceWhenStreamWrapperRegistrationFails() {
    RuntimeException failure = new IllegalStateException("wrapper registration failed");
    doThrow(failure).when(request).addHttpStreamWrapper(any());

    assertThatThrownBy(() -> helper.start(Context.root(), request, response)).isSameAs(failure);

    verify(request).addFailureListener(failureListener.capture());
    verify(request).addHttpStreamWrapper(streamWrapper.capture());
    failureListener.getValue().accept(new IllegalStateException("late failure"));
    streamWrapper.getValue().apply(mock(HttpStream.class)).succeeded();

    verify(instrumenter).end(any(), eq(request), eq(response), any());
    verify(instrumenter).end(any(), eq(request), eq(response), eq(failure));
  }

  @Test
  void completionOwnsOperationAfterSuccessfulSetup() {
    Context context = helper.start(Context.root(), request, response);
    verify(instrumenter, never()).end(any(), any(), any(), any());
    verify(request).addHttpStreamWrapper(streamWrapper.capture());
    HttpStream stream = mock(HttpStream.class);

    streamWrapper.getValue().apply(stream).succeeded();

    verify(instrumenter).end(eq(context), eq(request), eq(response), isNull());
    verify(stream).succeeded();
  }

  @Test
  void failureAndCompletionShareOwnership() {
    Context context = helper.start(Context.root(), request, response);
    verify(request).addFailureListener(failureListener.capture());
    verify(request).addHttpStreamWrapper(streamWrapper.capture());
    RuntimeException failure = new IllegalStateException("request failed");
    HttpStream stream = mock(HttpStream.class);

    failureListener.getValue().accept(failure);
    streamWrapper.getValue().apply(stream).failed(failure);
    helper.end(context, request, response, failure);

    verify(instrumenter).end(eq(context), eq(request), eq(response), eq(failure));
    verify(stream).failed(failure);
  }
}
