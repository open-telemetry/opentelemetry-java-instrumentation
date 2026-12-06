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
import jakarta.servlet.AsyncContext;
import jakarta.servlet.Servlet;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.Writer;
import org.eclipse.jetty.servlet.ErrorPageErrorHandler;
import org.eclipse.jetty.servlet.ServletContextHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JettyServlet5ForwardTest extends JettyDispatchTest {
  private static final String CACHED_WRITER = JettyServlet5ForwardTest.class.getName() + ".writer";

  @Override
  public Class<? extends Servlet> servlet() {
    return TestServlet5.Sync.class; // dispatch to sync servlet
  }

  @Override
  protected void setupServlets(ServletContextHandler context) throws Exception {
    super.setupServlets(context);
    addServlet(context, "/snippetReplacement", TestServlet5.SnippetReplacement.class);
    addServlet(context, "/snippetIncludeReset", TestServlet5.SnippetIncludeReset.class);
    context.addServlet(AsyncReset.class, "/snippetAsyncReset").setAsyncSupported(true);
    addServlet(context, "/snippetAsyncReplacement", AsyncReplacement.class);
    context.addServlet(AsyncAppend.class, "/snippetAsyncAppend").setAsyncSupported(true);
    addServlet(context, "/snippetAsyncAppendTarget", AsyncAppendTarget.class);
    addServlet(context, "/snippetError", SnippetError.class);
    addServlet(context, "/snippetErrorPage", SnippetErrorPage.class);
    addServlet(context, "/snippetInclude", SnippetInclude.class);
    addServlet(context, "/snippetIncluded", SnippetIncluded.class);
    ErrorPageErrorHandler errorHandler =
        new ErrorPageErrorHandler() {
          @Override
          protected void handleErrorPage(
              HttpServletRequest request, Writer writer, int code, String message)
              throws IOException {
            Throwable th = (Throwable) request.getAttribute("jakarta.servlet.error.exception");
            writer.write(th != null ? th.getMessage() : message);
          }
        };
    errorHandler.addErrorPage(SnippetException.class, "/snippetErrorPage");
    context.setErrorHandler(errorHandler);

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
        "rejectedForward",
        "includeReset",
        "includeResetBuffer"
      })
  void snippetBodyReplacement(String operation) {
    assertSnippetBodyReplacement(operation);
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
        "cachedStreamForward"
      })
  void snippetBodyReplacementWithDeclaredLength(String operation) {
    assertSnippetBodyReplacement(operation, true);
  }

  @Test
  void ambiguousIncludeResetDoesNotCompletePartialHead() {
    assertAmbiguousIncludeReset();
  }

  @Test
  void rawAsyncResponseResetBeforeDispatch() {
    assertReplacement("snippetAsyncReset", 200, null, AsyncReplacement.BODY);
  }

  @ParameterizedTest
  @ValueSource(strings = {"wrapper", "raw", "absent"})
  void asyncDispatchPreservesBodyAndContentLength(String lengthMode) {
    String snippet = "<!-- snippet -->";
    ExperimentalSnippetHolder.setSnippet(snippet);
    try {
      ServerEndpoint endpoint =
          new ServerEndpoint(
              "SNIPPET_ASYNC_APPEND", "snippetAsyncAppend?lengthMode=" + lengthMode, 200, "");
      AggregatedHttpResponse response = client.execute(request(endpoint, "GET")).aggregate().join();
      assertThat(response.status().code()).isEqualTo(200);
      if ("absent".equals(lengthMode)) {
        assertThat(response.headers().get("X-Async-Length")).isEqualTo("absent");
        assertThat(response.contentUtf8())
            .isEqualTo(AsyncAppend.BODY.replace("<head>", "<head>" + snippet))
            .containsOnlyOnce(snippet);
      } else {
        assertThat(response.headers().get("X-Async-Length"))
            .isEqualTo(Integer.toString(AsyncAppend.BODY.length()));
        assertThat(response.contentUtf8()).isEqualTo(AsyncAppend.BODY);
        assertThat(response.headers().contentLength()).isEqualTo(AsyncAppend.BODY.length());
      }
      testing().waitForTraces(1);
    } finally {
      ExperimentalSnippetHolder.setSnippet("");
    }
  }

  @Test
  void errorDispatchReplacesDiscardedBody() {
    ExperimentalSnippetHolder.setSnippet("<!-- snippet -->");
    try {
      ServerEndpoint endpoint = new ServerEndpoint("SNIPPET_ERROR", "snippetError", 500, "");
      AggregatedHttpResponse response = client.execute(request(endpoint, "GET")).aggregate().join();
      assertThat(response.status().code()).isEqualTo(500);
      assertThat(response.headers().get("X-Snippet-Dispatcher")).isEqualTo("ERROR");
      assertThat(response.contentUtf8()).isEqualTo(SnippetErrorPage.BODY);
      assertThat(response.headers().contentLength()).isEqualTo(SnippetErrorPage.BODY.length());
      testing().waitForTraces(1);
    } finally {
      ExperimentalSnippetHolder.setSnippet("");
    }
  }

  @Test
  void errorDispatchSwitchesFromWriterToStreamAfterDiscard() {
    assertReplacement("snippetError?streamPage=true", 500, "ERROR", SnippetErrorPage.BODY);
  }

  @Test
  void ignoredIncludeLengthDoesNotPreventInjection() {
    String snippet = "<!-- snippet -->";
    ExperimentalSnippetHolder.setSnippet(snippet);
    try {
      ServerEndpoint endpoint = new ServerEndpoint("SNIPPET_INCLUDE", "snippetInclude", 200, "");
      AggregatedHttpResponse response = client.execute(request(endpoint, "GET")).aggregate().join();
      assertThat(response.status().code()).isEqualTo(200);
      assertThat(response.headers().get("X-Include-Length")).isEqualTo("absent");
      assertThat(response.contentUtf8())
          .isEqualTo(SnippetIncluded.BODY.replace("<head>", "<head>" + snippet))
          .containsOnlyOnce(snippet);
      testing().waitForTraces(1);
    } finally {
      ExperimentalSnippetHolder.setSnippet("");
    }
  }

  public static class SnippetInclude extends HttpServlet {
    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
        throws ServletException, IOException {
      response.setContentType("text/html");
      request.getRequestDispatcher("/snippetIncluded").include(request, response);
      response.setHeader(
          "X-Include-Length", response.getHeader("Content-Length") == null ? "absent" : "present");
    }
  }

  public static class SnippetIncluded extends HttpServlet {
    private static final String BODY = "<html><head></head><body>Included</body></html>";

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
        throws IOException {
      response.setContentLength(100);
      response.getWriter().write(BODY);
    }
  }

  private void assertReplacement(String path, int status, String dispatcher, String body) {
    String snippet = "<!-- snippet -->";
    ExperimentalSnippetHolder.setSnippet(snippet);
    try {
      ServerEndpoint endpoint = new ServerEndpoint("SNIPPET_DISPATCH", path, status, "");
      AggregatedHttpResponse response = client.execute(request(endpoint, "GET")).aggregate().join();
      assertThat(response.status().code()).isEqualTo(status);
      if (dispatcher != null) {
        assertThat(response.headers().get("X-Snippet-Dispatcher")).isEqualTo(dispatcher);
      }
      assertThat(response.contentUtf8())
          .isEqualTo(body.replace("<head>", "<head>" + snippet))
          .containsOnlyOnce(snippet);
      if (dispatcher != null) {
        assertThat(response.headers().contentLength()).isEqualTo(response.content().length());
      }
      testing().waitForTraces(1);
    } finally {
      ExperimentalSnippetHolder.setSnippet("");
    }
  }

  public static class AsyncReset extends HttpServlet {
    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
        throws IOException {
      response.setContentType("text/html");
      PrintWriter writer = response.getWriter();
      writer.write("<head>discard me");
      request.setAttribute(CACHED_WRITER, writer);
      AsyncContext async = request.startAsync();
      async.getResponse().resetBuffer();
      async.dispatch("/snippetAsyncReplacement");
    }
  }

  public static class AsyncReplacement extends HttpServlet {
    private static final String BODY = "<html><head></head><body>Async page</body></html>";

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
        throws IOException {
      response.setContentType("text/html;charset=UTF-8");
      PrintWriter savedWriter = (PrintWriter) request.getAttribute(CACHED_WRITER);
      PrintWriter writer = response.getWriter();
      savedWriter.write("<html><he");
      writer.write("ad>");
      savedWriter.write("</head><body>Async page</body></html>");
    }
  }

  public static class AsyncAppend extends HttpServlet {
    private static final String BODY = "<html><head></head><body>Async append</body></html>";

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
        throws IOException {
      response.setContentType("text/html;charset=UTF-8");
      String lengthMode = request.getParameter("lengthMode");
      if ("wrapper".equals(lengthMode)) {
        response.setContentLength(BODY.length());
      }
      response.getWriter().write("<html><he");
      AsyncContext async = request.startAsync();
      HttpServletResponse asyncResponse = (HttpServletResponse) async.getResponse();
      if ("raw".equals(lengthMode)) {
        asyncResponse.setContentLength(BODY.length());
      }
      String length = asyncResponse.getHeader("Content-Length");
      asyncResponse.setHeader("X-Async-Length", length == null ? "absent" : length);
      async.dispatch("/snippetAsyncAppendTarget");
    }
  }

  public static class AsyncAppendTarget extends HttpServlet {
    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
        throws IOException {
      response.getWriter().write("ad></head><body>Async append</body></html>");
    }
  }

  public static class SnippetError extends HttpServlet {
    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
        throws IOException, ServletException {
      response.setContentType("text/html");
      if (request.getParameter("streamPage") != null) {
        response.getWriter().write("<head>discard me");
      } else {
        response.setContentLength(1000);
        response.getOutputStream().write("<head>discard me".getBytes(UTF_8));
      }
      throw new SnippetException();
    }
  }

  public static class SnippetException extends ServletException {}

  public static class SnippetErrorPage extends HttpServlet {
    private static final String BODY = "<html><head></head><body>Error page</body></html>";

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
        throws IOException {
      response.setHeader("X-Snippet-Dispatcher", request.getDispatcherType().name());
      response.setContentType("text/html;charset=UTF-8");
      if (request.getParameter("streamPage") != null) {
        response.getOutputStream().write(BODY.getBytes(UTF_8));
      } else {
        response.setContentLength(BODY.length());
        response.getWriter().write(BODY);
      }
    }
  }
}
