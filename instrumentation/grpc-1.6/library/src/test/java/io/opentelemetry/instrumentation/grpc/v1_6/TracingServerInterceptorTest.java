/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.grpc.v1_6;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import example.GreeterGrpc;
import example.Helloworld;
import io.grpc.Attributes;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.Status;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class TracingServerInterceptorTest {

  @SuppressWarnings("unchecked")
  private final Instrumenter<GrpcRequest, Status> instrumenter = mock(Instrumenter.class);

  @SuppressWarnings("unchecked")
  private final ServerCall<Helloworld.Request, Helloworld.Response> call = mock(ServerCall.class);

  private final TracingServerInterceptor interceptor =
      new TracingServerInterceptor(instrumenter, false, false);

  @BeforeEach
  void setUp() {
    when(call.getAuthority()).thenReturn("localhost");
    when(call.getMethodDescriptor()).thenReturn(GreeterGrpc.METHOD_SAY_HELLO);
    when(call.getAttributes()).thenReturn(Attributes.EMPTY);
    when(instrumenter.shouldStart(any(), any())).thenReturn(true);
    when(instrumenter.start(any(), any())).thenReturn(Context.root());
  }

  @Test
  void startCallFailureEndsOnce() {
    IllegalStateException failure = new IllegalStateException("start failed");

    assertThatThrownBy(
            () ->
                interceptor.interceptCall(
                    call,
                    new Metadata(),
                    (wrappedCall, headers) -> {
                      throw failure;
                    }))
        .isSameAs(failure);

    verify(instrumenter).end(any(), any(), eq(Status.UNKNOWN), same(failure));
  }

  @Test
  void closeFailureDuringStartCallEndsOnce() {
    IllegalStateException failure = new IllegalStateException("close failed");
    doThrow(failure).when(call).close(eq(Status.INTERNAL), any());

    assertThatThrownBy(
            () ->
                interceptor.interceptCall(
                    call,
                    new Metadata(),
                    (wrappedCall, headers) -> {
                      wrappedCall.close(Status.INTERNAL, headers);
                      return new ServerCall.Listener<Helloworld.Request>() {};
                    }))
        .isSameAs(failure);

    verify(instrumenter).end(any(), any(), eq(Status.INTERNAL), same(failure));
    verify(instrumenter, times(1)).end(any(), any(), any(), any());
  }

  @ParameterizedTest
  @MethodSource("callbacks")
  void closeFailureDuringListenerCallbackEndsOnce(
      Consumer<ServerCall.Listener<Helloworld.Request>> callback) {
    IllegalStateException failure = new IllegalStateException("close failed");
    doThrow(failure).when(call).close(eq(Status.INTERNAL), any());
    ServerCall.Listener<Helloworld.Request> listener =
        interceptor.interceptCall(
            call,
            new Metadata(),
            (wrappedCall, headers) ->
                new ServerCall.Listener<Helloworld.Request>() {
                  @Override
                  public void onHalfClose() {
                    wrappedCall.close(Status.INTERNAL, headers);
                  }

                  @Override
                  public void onReady() {
                    onHalfClose();
                  }

                  @Override
                  public void onCancel() {
                    onHalfClose();
                  }

                  @Override
                  public void onComplete() {
                    onHalfClose();
                  }
                });

    assertThatThrownBy(() -> callback.accept(listener)).isSameAs(failure);

    verify(instrumenter).end(any(), any(), eq(Status.INTERNAL), same(failure));
    verify(instrumenter, times(1)).end(any(), any(), any(), any());
  }

  private static Stream<Consumer<ServerCall.Listener<Helloworld.Request>>> callbacks() {
    return Stream.of(
        ServerCall.Listener::onHalfClose,
        ServerCall.Listener::onReady,
        ServerCall.Listener::onCancel,
        ServerCall.Listener::onComplete);
  }

  @Test
  void closeFailureAfterConcurrentCancellationDoesNotEndAgain() throws Exception {
    CountDownLatch closing = new CountDownLatch(1);
    CountDownLatch cancelled = new CountDownLatch(1);
    IllegalStateException failure = new IllegalStateException("close failed");
    doAnswer(
            invocation -> {
              closing.countDown();
              assertThat(cancelled.await(10, SECONDS)).isTrue();
              throw failure;
            })
        .when(call)
        .close(eq(Status.INTERNAL), any());
    AtomicReference<ServerCall<Helloworld.Request, Helloworld.Response>> tracedCall =
        new AtomicReference<>();
    ServerCall.Listener<Helloworld.Request> listener =
        interceptor.interceptCall(
            call,
            new Metadata(),
            (wrappedCall, headers) -> {
              tracedCall.set(wrappedCall);
              return new ServerCall.Listener<Helloworld.Request>() {};
            });
    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      Future<?> close =
          executor.submit(
              () ->
                  assertThatThrownBy(() -> tracedCall.get().close(Status.INTERNAL, new Metadata()))
                      .isSameAs(failure));
      assertThat(closing.await(10, SECONDS)).isTrue();
      listener.onCancel();
      cancelled.countDown();
      close.get(10, SECONDS);
    } finally {
      cancelled.countDown();
      executor.shutdownNow();
    }

    verify(instrumenter).end(any(), any(), eq(Status.CANCELLED), isNull());
    verify(instrumenter, times(1)).end(any(), any(), any(), any());
  }

  @Test
  void successfulCloseWaitsForCompletionNotification() {
    ServerCall.Listener<Helloworld.Request> listener =
        interceptor.interceptCall(
            call,
            new Metadata(),
            (wrappedCall, headers) -> {
              wrappedCall.close(Status.OK, headers);
              return new ServerCall.Listener<Helloworld.Request>() {};
            });

    verify(instrumenter, never()).end(any(), any(), any(), any());

    listener.onComplete();

    verify(instrumenter).end(any(), any(), eq(Status.OK), isNull());
  }
}
