/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v3_0;

import static java.util.Collections.emptyEnumeration;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.io.IOException;
import javax.servlet.AsyncContext;
import javax.servlet.AsyncEvent;
import javax.servlet.AsyncListener;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletRequestWrapper;
import javax.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.ArgumentCaptor;

class Servlet3AsyncStartTest {

  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void attachesListenerOnlyAfterSuccessfulStart() throws ServletException, IOException {
    HttpServletRequest delegate = mock(HttpServletRequest.class);
    HttpServletRequest request = new HttpServletRequestWrapper(delegate);
    HttpServletResponse response = mock(HttpServletResponse.class);
    AsyncContext asyncContext = mock(AsyncContext.class);
    IllegalArgumentException failure = new IllegalArgumentException("invalid async request");
    when(delegate.getMethod()).thenReturn("GET");
    when(delegate.getProtocol()).thenReturn("HTTP/1.1");
    when(delegate.getRequestURI()).thenReturn("/async");
    when(delegate.getHeaderNames()).thenReturn(emptyEnumeration());
    when(delegate.getAttributeNames()).thenReturn(emptyEnumeration());
    when(delegate.startAsync(delegate, response)).thenThrow(failure);
    when(delegate.startAsync()).thenReturn(asyncContext);
    when(delegate.getAsyncContext()).thenReturn(asyncContext);
    when(response.getStatus()).thenReturn(200);

    ArgumentCaptor<AsyncListener> listener = ArgumentCaptor.forClass(AsyncListener.class);
    HttpServlet servlet =
        new HttpServlet() {
          @Override
          protected void doGet(HttpServletRequest req, HttpServletResponse resp) {
            assertThatThrownBy(() -> req.startAsync(delegate, resp)).isSameAs(failure);
            verify(delegate, never()).getAsyncContext();

            assertThat(req.startAsync()).isSameAs(asyncContext);
            verify(asyncContext).addListener(listener.capture(), same(req), same(resp));
          }
        };

    servlet.service(request, response);
    assertThat(testing.spans()).isEmpty();
    listener.getValue().onComplete(new AsyncEvent(asyncContext, request, response));
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span -> span.hasKind(SpanKind.SERVER).hasNoParent()));
  }
}
