/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v2_2;

import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static java.util.Collections.emptyEnumeration;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.io.IOException;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.MockMakers;

class Servlet22Test {

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void capturesResponseStatus() throws ServletException, IOException {
    HttpServletRequest request = mock(HttpServletRequest.class);
    when(request.getMethod()).thenReturn("GET");
    when(request.getProtocol()).thenReturn("HTTP/1.1");
    when(request.getServletPath()).thenReturn("/baseline");
    when(request.getHeaderNames()).thenReturn(emptyEnumeration());
    when(request.getAttributeNames()).thenReturn(emptyEnumeration());

    HttpServlet servlet =
        new HttpServlet() {
          @Override
          protected void doGet(HttpServletRequest request, HttpServletResponse response) {
            response.setStatus(HttpServletResponse.SC_CREATED);
          }
        };
    HttpServletResponse response =
        mock(TestResponse.class, withSettings().mockMaker(MockMakers.SUBCLASS));
    servlet.service(request, response);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("GET /baseline")
                .hasKind(SpanKind.SERVER)
                .hasAttribute(HTTP_RESPONSE_STATUS_CODE, (long) HttpServletResponse.SC_CREATED)));
  }

  abstract static class TestResponse implements HttpServletResponse {
    // Keep a concrete method for the agent to instrument.
    @Override
    public final void setStatus(int status) {}
  }
}
