/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.okhttp.v2_2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.squareup.okhttp.Interceptor;
import com.squareup.okhttp.Request;
import com.squareup.okhttp.Response;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.context.propagation.TextMapPropagator;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import java.io.IOException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TracingInterceptorTest {
  @Mock private Instrumenter<Request, Response> instrumenter;
  @Mock private TextMapPropagator propagator;
  @Mock private Interceptor.Chain chain;
  @Mock private Response response;
  @Captor private ArgumentCaptor<Request> propagatedRequest;

  private final Request request = new Request.Builder().url("http://localhost/").build();
  private final Context parentContext = Context.current();
  private final Context context = parentContext.with(ContextKey.named("operation"), "value");
  private TracingInterceptor interceptor;

  @BeforeEach
  void setUp() {
    interceptor = new TracingInterceptor(instrumenter, ContextPropagators.create(propagator));
    when(chain.request()).thenReturn(request);
    when(instrumenter.shouldStart(parentContext, request)).thenReturn(true);
    when(instrumenter.start(parentContext, request)).thenReturn(context);
  }

  @Test
  void endsOperationWhenInjectionFails() throws IOException {
    RuntimeException failure = new IllegalStateException("injection failed");
    doAnswer(invocation -> {
      assertThat(Context.current()).isSameAs(parentContext);
      assertThat(invocation.getArgument(0, Context.class)).isSameAs(context);
      throw failure;
    })
        .when(propagator)
        .inject(eq(context), any(Request.Builder.class), any());

    assertThatThrownBy(() -> interceptor.intercept(chain)).isSameAs(failure);

    verify(instrumenter).end(context, request, null, failure);
    verify(chain, never()).proceed(any());
    assertThat(Context.current()).isSameAs(parentContext);
  }

  @Test
  void closesScopeBeforeEndingFailedOperation() throws IOException {
    IOException failure = new IOException("request failed");
    when(chain.proceed(any())).thenAnswer(invocation -> {
      assertThat(Context.current()).isSameAs(context);
      throw failure;
    });
    doAnswer(invocation -> {
      assertThat(Context.current()).isSameAs(parentContext);
      return null;
    })
        .when(instrumenter)
        .end(eq(context), any(), isNull(), eq(failure));

    assertThatThrownBy(() -> interceptor.intercept(chain)).isSameAs(failure);

    verify(instrumenter).end(eq(context), any(), isNull(), eq(failure));
    assertThat(Context.current()).isSameAs(parentContext);
  }

  @Test
  void proceedsWithOperationContextAndEndsOnSuccess() throws IOException {
    when(chain.proceed(any())).thenAnswer(invocation -> {
      assertThat(Context.current()).isSameAs(context);
      return response;
    });

    assertThat(interceptor.intercept(chain)).isSameAs(response);

    verify(chain).proceed(propagatedRequest.capture());
    verify(propagator).inject(eq(context), any(Request.Builder.class), any());
    verify(instrumenter).end(context, propagatedRequest.getValue(), response, null);
    assertThat(Context.current()).isSameAs(parentContext);
  }
}
