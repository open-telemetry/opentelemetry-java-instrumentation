/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v5_0.tomcat;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;

import io.opentelemetry.instrumentation.servlet.v5_0.tomcat.BaseTomcatDispatchTest;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.HttpServerInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint;
import io.opentelemetry.javaagent.bootstrap.servlet.ExperimentalSnippetHolder;
import io.opentelemetry.testing.internal.armeria.common.AggregatedHttpResponse;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.apache.catalina.Context;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TomcatDispatchTest extends BaseTomcatDispatchTest {
  @RegisterExtension
  private static final InstrumentationExtension testing =
      HttpServerInstrumentationExtension.forAgent();

  @Override
  protected void setupServlets(Context context) throws Exception {
    super.setupServlets(context);
    addServlet(context, "/snippetInclude", SnippetInclude.class);
    addServlet(context, "/snippetIncluded", SnippetIncluded.class);
  }

  @ParameterizedTest
  @ValueSource(strings = {"writer", "stream", "outerLength"})
  void ignoredIncludeLengthDoesNotPreventInjection(String mode) {
    String snippet = "<!-- snippet -->";
    ExperimentalSnippetHolder.setSnippet(snippet);
    try {
      ServerEndpoint endpoint =
          new ServerEndpoint("SNIPPET_INCLUDE", "snippetInclude?mode=" + mode, 200, "");
      AggregatedHttpResponse response = client.execute(request(endpoint, "GET")).aggregate().join();
      assertThat(response.status().code()).isEqualTo(200);
      if ("outerLength".equals(mode)) {
        assertThat(response.contentUtf8()).isEqualTo(SnippetIncluded.BODY);
        assertThat(response.headers().contentLength()).isEqualTo(SnippetIncluded.BODY.length());
      } else {
        assertThat(response.contentUtf8())
            .isEqualTo(SnippetIncluded.BODY.replace("<head>", "<head>" + snippet))
            .containsOnlyOnce(snippet);
      }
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
      if ("outerLength".equals(request.getParameter("mode"))) {
        response.setContentLength(SnippetIncluded.BODY.length());
      }
      request.getRequestDispatcher("/snippetIncluded").include(request, response);
    }
  }

  public static class SnippetIncluded extends HttpServlet {
    private static final String BODY = "<html><head></head><body>Included</body></html>";

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
        throws IOException {
      response.setContentLength(100);
      if ("stream".equals(request.getParameter("mode"))) {
        response.getOutputStream().write(BODY.getBytes(StandardCharsets.UTF_8));
      } else {
        response.getWriter().write(BODY);
      }
    }
  }
}
