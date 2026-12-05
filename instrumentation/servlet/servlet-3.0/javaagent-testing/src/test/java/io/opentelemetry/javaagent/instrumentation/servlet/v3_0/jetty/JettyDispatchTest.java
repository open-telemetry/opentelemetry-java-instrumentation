/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v3_0.jetty;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;

import io.opentelemetry.instrumentation.servlet.v3_0.jetty.BaseJettyDispatchTest;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.HttpServerInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint;
import io.opentelemetry.javaagent.bootstrap.servlet.ExperimentalSnippetHolder;
import io.opentelemetry.testing.internal.armeria.common.AggregatedHttpResponse;
import java.io.IOException;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.servlet.ServletContextHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JettyDispatchTest extends BaseJettyDispatchTest {
  private static final String SNIPPET = "<!-- snippet -->";
  private static final String REPLACEMENT =
      "<html><body>0123456789012345678901234567890123456</body></html>";

  @RegisterExtension
  private static final InstrumentationExtension testing =
      HttpServerInstrumentationExtension.forAgent();

  @Override
  protected void setupServlets(ServletContextHandler context) throws Exception {
    super.setupServlets(context);
    addServlet(context, "/snippetInclude", SnippetInclude.class);
    addServlet(context, "/snippetIncluded", SnippetIncluded.class);
    addServlet(context, "/snippetIncludeOwnership", SnippetIncludeOwnership.class);
    addServlet(context, "/snippetRedeclareLength", SnippetRedeclareLength.class);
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

  @ParameterizedTest
  @ValueSource(strings = {"set", "add", "unprefixed", "outside", "wrongPrefix"})
  void includeLengthOwnership(String mode) {
    ExperimentalSnippetHolder.setSnippet(SNIPPET);
    try {
      ServerEndpoint endpoint =
          new ServerEndpoint("SNIPPET_OWNERSHIP", "snippetIncludeOwnership?mode=" + mode, 200, "");
      AggregatedHttpResponse response = client.execute(request(endpoint, "GET")).aggregate().join();
      int originalLength = SnippetIncluded.BODY.length();
      int adjustedLength = originalLength + SNIPPET.length();
      boolean accepted =
          "set".equals(mode)
              || ("add".equals(mode)
                  && Server.getVersion().matches("8\\..*|9\\.0\\.[0-3](\\D.*)?"));
      assertThat(response.status().code()).isEqualTo(200);
      assertThat(response.headers().get("X-Length-Before-Reset"))
          .isEqualTo(Integer.toString(adjustedLength));
      assertThat(response.headers().get("X-Length-After-Reset"))
          .isEqualTo(Integer.toString(accepted ? adjustedLength : originalLength));
      assertThat(REPLACEMENT.length()).isEqualTo(adjustedLength);
      assertThat(response.contentUtf8()).isEqualTo(REPLACEMENT);
      testing().waitForTraces(1);
    } finally {
      ExperimentalSnippetHolder.setSnippet("");
    }
  }

  public static class SnippetIncludeOwnership extends HttpServlet {
    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
        throws ServletException, IOException {
      String body = SnippetIncluded.BODY;
      response.setContentType("text/html");
      response.setContentLength(body.length());
      response.getWriter().write("<html><head>");
      String adjustedLength = response.getHeader("Content-Length");
      request.setAttribute("adjustedLength", adjustedLength);
      response.setHeader("X-Length-Before-Reset", adjustedLength);
      if ("outside".equals(request.getParameter("mode"))) {
        response.setHeader("org.eclipse.jetty.server.include.content-length", adjustedLength);
      } else {
        request.getRequestDispatcher("/snippetRedeclareLength").include(request, response);
      }
      response.resetBuffer();
      response.setHeader("X-Length-After-Reset", response.getHeader("Content-Length"));
      if (!"set".equals(request.getParameter("mode"))) {
        response.setContentLength(Integer.parseInt(adjustedLength));
      }
      response.getWriter().write(REPLACEMENT);
    }
  }

  public static class SnippetRedeclareLength extends HttpServlet {
    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) {
      String mode = request.getParameter("mode");
      String header = "org.eclipse.jetty.server.include.content-length";
      if ("unprefixed".equals(mode)) {
        header = "content-length";
      } else if ("wrongPrefix".equals(mode)) {
        header = "org.eclipse.jetty.server.Include.content-length";
      }
      String length = (String) request.getAttribute("adjustedLength");
      if ("add".equals(mode)) {
        response.addHeader(header, length);
      } else {
        response.setHeader(header, length);
      }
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
}
