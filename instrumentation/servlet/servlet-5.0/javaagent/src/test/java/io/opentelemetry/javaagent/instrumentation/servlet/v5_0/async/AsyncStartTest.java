/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v5_0.async;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import jakarta.servlet.AsyncContext;
import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletRequestWrapper;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.ArgumentCaptor;

class AsyncStartTest {
  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void nonHttpRequestDoesNotPreventAsyncCompletion() throws IOException {
    ServletRequest delegate = mock(ServletRequest.class);
    ServletRequest request = new ServletRequestWrapper(new ServletRequestWrapper(delegate));
    AsyncContext asyncContext = mock(AsyncContext.class);
    when(delegate.startAsync()).thenReturn(asyncContext);

    assertThat(request.startAsync()).isSameAs(asyncContext);
    assertHttpAsyncCompletion();
  }

  @Test
  void nonHttpRequestFailureDoesNotPreventAsyncCompletion() throws IOException {
    ServletRequest delegate = mock(ServletRequest.class);
    ServletRequest request = new ServletRequestWrapper(new ServletRequestWrapper(delegate));
    ServletResponse response = mock(ServletResponse.class);
    IllegalStateException failure = new IllegalStateException("Async is not supported");
    when(delegate.startAsync(request, response)).thenThrow(failure);

    assertThatThrownBy(() -> request.startAsync(request, response)).isSameAs(failure);
    assertHttpAsyncCompletion();
  }

  private static void assertHttpAsyncCompletion() throws IOException {
    AsyncContext asyncContext = mock(AsyncContext.class);
    HttpServletRequest delegate = mock(HttpServletRequest.class);
    when(delegate.getMethod()).thenReturn("GET");
    when(delegate.getRequestURI()).thenReturn("/async");
    when(delegate.getContextPath()).thenReturn("");
    when(delegate.startAsync()).thenReturn(asyncContext);
    when(delegate.getAsyncContext()).thenReturn(asyncContext);
    HttpServletRequest request = new HttpServletRequestWrapper(delegate);
    HttpServletResponse response = mock(HttpServletResponse.class);
    when(response.getStatus()).thenReturn(200);

    new AsyncStartFilter().doFilter(request, response, mock(FilterChain.class));

    assertThat(testing.spans()).isEmpty();
    ArgumentCaptor<AsyncListener> listener = ArgumentCaptor.forClass(AsyncListener.class);
    verify(asyncContext).addListener(listener.capture(), same(request), same(response));
    listener.getValue().onComplete(new AsyncEvent(asyncContext, request, response));
    testing.waitAndAssertTraces(
        trace -> trace.hasSpansSatisfyingExactly(span -> span.hasKind(SpanKind.SERVER)));
  }

  private static final class AsyncStartFilter implements Filter {
    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain) {
      request.startAsync();
    }
  }
}
