/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v5_0.jetty.dispatch;

import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.AUTH_REQUIRED;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.CAPTURE_HEADERS;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.CAPTURE_PARAMETERS;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.ERROR;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.EXCEPTION;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.INDEXED_CHILD;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.QUERY_PARAM;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.REDIRECT;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.SUCCESS;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import io.opentelemetry.instrumentation.servlet.v5_0.RequestDispatcherServlet;
import io.opentelemetry.instrumentation.servlet.v5_0.TestServlet5;
import io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint;
import io.opentelemetry.javaagent.bootstrap.servlet.ExperimentalSnippetHolder;
import io.opentelemetry.testing.internal.armeria.common.AggregatedHttpResponse;
import jakarta.servlet.Servlet;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import java.io.IOException;
import org.eclipse.jetty.http.HttpHeader;
import org.eclipse.jetty.server.Response;
import org.eclipse.jetty.servlet.ServletContextHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JettyServlet5ForwardTest extends JettyDispatchTest {
  @Override
  public Class<? extends Servlet> servlet() {
    return TestServlet5.Sync.class; // dispatch to sync servlet
  }

  @Override
  protected void setupServlets(ServletContextHandler context) throws Exception {
    super.setupServlets(context);
    addServlet(context, "/snippetReplacement", TestServlet5.SnippetReplacement.class);
    addServlet(context, "/snippetEnumLengthReset", JettyEnumLengthReset.class);

    addServlet(context, "/dispatch" + SUCCESS.getPath(), RequestDispatcherServlet.Forward.class);
    addServlet(
        context, "/dispatch" + HTML_PRINT_WRITER.getPath(), RequestDispatcherServlet.Forward.class);
    addServlet(
        context,
        "/dispatch" + HTML_SERVLET_OUTPUT_STREAM.getPath(),
        RequestDispatcherServlet.Forward.class);
    addServlet(
        context, "/dispatch" + QUERY_PARAM.getPath(), RequestDispatcherServlet.Forward.class);
    addServlet(context, "/dispatch" + REDIRECT.getPath(), RequestDispatcherServlet.Forward.class);
    addServlet(context, "/dispatch" + ERROR.getPath(), RequestDispatcherServlet.Forward.class);
    addServlet(context, "/dispatch" + EXCEPTION.getPath(), RequestDispatcherServlet.Forward.class);
    addServlet(
        context, "/dispatch" + AUTH_REQUIRED.getPath(), RequestDispatcherServlet.Forward.class);
    addServlet(
        context, "/dispatch" + CAPTURE_HEADERS.getPath(), RequestDispatcherServlet.Forward.class);
    addServlet(
        context,
        "/dispatch" + CAPTURE_PARAMETERS.getPath(),
        RequestDispatcherServlet.Forward.class);
    addServlet(
        context, "/dispatch" + INDEXED_CHILD.getPath(), RequestDispatcherServlet.Forward.class);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "reset",
        "resetBuffer",
        "partialResetBuffer",
        "writerResetBuffer",
        "sameLength",
        "forward",
        "writerToStreamForward",
        "streamToWriterForward",
        "cachedWriterForward",
        "cachedStreamForward",
        "rejectedForward"
      })
  void snippetBodyReplacement(String operation) {
    assertSnippetBodyReplacement(operation);
  }

  @Test
  void enumHeaderLengthIsPreservedAcrossResetBuffer() {
    String snippet = "<!-- snippet -->";
    ExperimentalSnippetHolder.setSnippet(snippet);
    try {
      ServerEndpoint endpoint =
          new ServerEndpoint("SNIPPET_ENUM_LENGTH_RESET", "snippetEnumLengthReset", 200, "");
      AggregatedHttpResponse response = client.execute(request(endpoint, "GET")).aggregate().join();
      int expectedLength = JettyEnumLengthReset.BODY.length() + 1 + snippet.length();
      assertThat(response.status().code()).isEqualTo(200);
      assertThat(response.contentUtf8()).isEqualTo("r".repeat(expectedLength));
      assertThat(response.headers().contentLength()).isEqualTo(expectedLength);
      testing().waitForTraces(1);
    } finally {
      ExperimentalSnippetHolder.setSnippet("");
    }
  }

  public static class JettyEnumLengthReset extends HttpServlet {
    private static final String BODY = "<head>discard me</head>";

    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response)
        throws IOException {
      response.setContentType("text/html");
      response.setContentLength(BODY.length() + 1);
      ServletOutputStream output = response.getOutputStream();
      output.write(BODY.getBytes(UTF_8));

      String adjustedLength = response.getHeader("Content-Length");
      jettyResponse(response).setHeader(HttpHeader.CONTENT_LENGTH, adjustedLength);
      response.resetBuffer();
      response.setContentType("text/plain");
      output.write("r".repeat(Integer.parseInt(adjustedLength)).getBytes(UTF_8));
    }

    private static Response jettyResponse(HttpServletResponse response) {
      while (response instanceof HttpServletResponseWrapper) {
        response = (HttpServletResponse) ((HttpServletResponseWrapper) response).getResponse();
      }
      return (Response) response;
    }
  }
}
