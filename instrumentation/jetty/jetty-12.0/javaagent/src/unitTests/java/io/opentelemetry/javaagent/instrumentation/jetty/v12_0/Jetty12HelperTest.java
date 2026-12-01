/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jetty.v12_0;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.javaagent.bootstrap.servlet.ServletAsyncContext;
import io.opentelemetry.javaagent.instrumentation.jetty.v12_0.Jetty12Helper.RequestCompletion;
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

  private final Context context = ServletAsyncContext.init(Context.root());
  private Jetty12Helper helper;

  @BeforeEach
  void setUp() {
    helper = new Jetty12Helper(instrumenter);
    when(instrumenter.start(eq(Context.root()), any())).thenReturn(context);
  }

  @Test
  void endsOperationOnceWhenReadOnlyRequestRejectsStreamWrapper() {
    Throwable asyncFailure = new IllegalStateException("async servlet failure");
    ServletAsyncContext.recordAsyncException(context, asyncFailure);
    Request readOnlyRequest = Request.asReadOnly(request);
    Throwable failure =
        catchThrowable(() -> helper.start(Context.root(), readOnlyRequest, response));

    assertThat(failure).isInstanceOf(UnsupportedOperationException.class);
    verify(request, never()).addHttpStreamWrapper(any());
    verify(request).addFailureListener(failureListener.capture());
    verify(instrumenter).end(context, readOnlyRequest, null, failure);

    failureListener.getValue().accept(new IllegalStateException("late failure"));

    verify(instrumenter).end(eq(context), eq(readOnlyRequest), any(), any());
    assertThat(ServletAsyncContext.getAsyncException(context, null)).isSameAs(asyncFailure);
  }

  @Test
  void failureAndCompletionShareOwnership() {
    RequestCompletion completion = helper.start(Context.root(), request, response);
    verify(request).addFailureListener(failureListener.capture());
    verify(request).addHttpStreamWrapper(streamWrapper.capture());
    RuntimeException failure = new IllegalStateException("request failed");
    HttpStream stream = mock(HttpStream.class);

    failureListener.getValue().accept(failure);
    streamWrapper.getValue().apply(stream).failed(failure);
    completion.end(failure);

    verify(instrumenter).end(completion.context(), request, response, failure);
    verify(stream).failed(failure);
  }
}
