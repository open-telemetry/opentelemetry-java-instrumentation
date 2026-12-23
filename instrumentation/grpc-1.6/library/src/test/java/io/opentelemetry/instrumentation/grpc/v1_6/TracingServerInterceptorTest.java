/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.grpc.v1_6;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TracingServerInterceptorTest {

  @SuppressWarnings("unchecked")
  private final Instrumenter<GrpcRequest, Status> instrumenter = mock(Instrumenter.class);

  // The delegate throws from close() without modeling transport behavior.
  @SuppressWarnings({"unchecked", "DoNotMock"})
  private final ServerCall<Helloworld.Request, Helloworld.Response> call = mock(ServerCall.class);

  private final IllegalStateException failure = new IllegalStateException("close failed");

  private final TracingServerInterceptor interceptor =
      new TracingServerInterceptor(instrumenter, false, false);

  @BeforeEach
  void setUp() {
    when(instrumenter.shouldStart(any(), any())).thenReturn(true);
    when(instrumenter.start(any(), any())).thenReturn(Context.root());
    when(call.getAttributes()).thenReturn(Attributes.EMPTY);
    when(call.getMethodDescriptor()).thenReturn(GreeterGrpc.METHOD_SAY_HELLO);
    doThrow(failure).when(call).close(any(), any());
  }

  @Test
  void closeFailureDuringStartCallEndsOnce() {
    assertThatThrownBy(() ->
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

  @Test
  void closeFailureDuringHalfCloseEndsOnce() {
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
                });

    assertThatThrownBy(listener::onHalfClose).isSameAs(failure);

    verify(instrumenter).end(any(), any(), eq(Status.INTERNAL), same(failure));
    verify(instrumenter, times(1)).end(any(), any(), any(), any());
  }
}
