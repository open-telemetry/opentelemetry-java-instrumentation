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
import org.eclipse.jetty.servlet.ServletContextHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class JettyDispatchTest extends BaseJettyDispatchTest {
  @RegisterExtension
  private static final InstrumentationExtension testing =
      HttpServerInstrumentationExtension.forAgent();

  @Override
  protected void setupServlets(ServletContextHandler context) throws Exception {
    super.setupServlets(context);
    addServlet(context, "/snippetInclude", SnippetInclude.class);
    addServlet(context, "/snippetIncluded", SnippetIncluded.class);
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
}
