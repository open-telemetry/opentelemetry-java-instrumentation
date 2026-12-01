/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v5_0.async;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import jakarta.servlet.AsyncContext;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletRequestWrapper;
import jakarta.servlet.ServletResponse;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AsyncStartTest {
  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void nonHttpRequest(boolean withArguments) {
    ServletRequest delegate = mock(ServletRequest.class);
    ServletRequest request = new ServletRequestWrapper(new ServletRequestWrapper(delegate));
    ServletResponse response = mock(ServletResponse.class);
    AsyncContext asyncContext = mock(AsyncContext.class);
    when(delegate.startAsync()).thenReturn(asyncContext);
    when(delegate.startAsync(request, response)).thenReturn(asyncContext);

    testing.runWithSpan(
        "parent",
        () ->
            assertThat(withArguments ? request.startAsync(request, response) : request.startAsync())
                .isSameAs(asyncContext));

    testing.waitAndAssertTraces(
        trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("parent")));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void nonHttpRequestFailure(boolean withArguments) {
    ServletRequest delegate = mock(ServletRequest.class);
    ServletRequest request = new ServletRequestWrapper(new ServletRequestWrapper(delegate));
    ServletResponse response = mock(ServletResponse.class);
    IllegalStateException failure = new IllegalStateException("Async is not supported");
    when(delegate.startAsync()).thenThrow(failure);
    when(delegate.startAsync(request, response)).thenThrow(failure);

    testing.runWithSpan(
        "parent",
        () ->
            assertThatThrownBy(
                    () -> {
                      if (withArguments) {
                        request.startAsync(request, response);
                      } else {
                        request.startAsync();
                      }
                    })
                .isSameAs(failure));

    testing.waitAndAssertTraces(
        trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("parent")));
  }
}
