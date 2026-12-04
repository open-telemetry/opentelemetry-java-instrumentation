/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v3_0.tomcat;

import static io.opentelemetry.instrumentation.servlet.v3_0.AbstractServlet3Test.HTML_PRINT_WRITER;
import static io.opentelemetry.instrumentation.servlet.v3_0.TestServlet3.SNIPPET_REPLACEMENT_TEXT;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.instrumentation.servlet.v3_0.TestServlet3;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.javaagent.bootstrap.servlet.ExperimentalSnippetHolder;
import io.opentelemetry.testing.internal.armeria.client.WebClient;
import io.opentelemetry.testing.internal.armeria.common.AggregatedHttpResponse;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.apache.catalina.Context;
import org.apache.catalina.LifecycleException;
import org.apache.catalina.connector.Connector;
import org.apache.catalina.connector.Response;
import org.apache.catalina.startup.Tomcat;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class Tomcat9NonPublicResponseContentLengthTest {
  private static final String SNIPPET = "<script>tomcat9</script>";

  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @TempDir private static File tempDir;

  private static Tomcat tomcat;
  private static WebClient client;

  @BeforeAll
  static void startServer() throws Exception {
    tomcat = new Tomcat();
    tomcat.setBaseDir(tempDir.getAbsolutePath());
    Connector connector =
        new Connector() {
          @Override
          public Response createResponse() {
            return new NonPublicResponse();
          }
        };
    connector.setPort(0);
    tomcat.setConnector(connector);
    Context context = tomcat.addContext("", tempDir.getAbsolutePath());
    Tomcat.addServlet(context, "sync", new TestServlet3.Sync());
    context.addServletMappingDecoded("/htmlPrintWriter", "sync");
    Tomcat.addServlet(context, "redeclaration", new SameLengthRedeclaration());
    context.addServletMappingDecoded("/sameLength", "redeclaration");
    tomcat.start();
    client = WebClient.of("http://localhost:" + connector.getLocalPort());
  }

  @AfterAll
  static void stopServer() throws LifecycleException {
    tomcat.stop();
    tomcat.destroy();
  }

  @BeforeEach
  void setSnippet() {
    ExperimentalSnippetHolder.setSnippet(SNIPPET);
  }

  @AfterEach
  void clearSnippet() {
    ExperimentalSnippetHolder.setSnippet("");
  }

  @Test
  void adjustsNumericLengthForNonPublicResponseSubclass() {
    assertResponse(
        "/htmlPrintWriter", HTML_PRINT_WRITER.getBody().replace("<head>", "<head>" + SNIPPET));
  }

  @ParameterizedTest
  @ValueSource(strings = {"long", "setHeader", "addHeader", "setIntHeader", "addIntHeader"})
  void acceptedSameLengthDeclarationRetainsReplacementBody(String setter) {
    assertResponse("/sameLength?setter=" + setter, SNIPPET_REPLACEMENT_TEXT);
  }

  private static void assertResponse(String path, String expected) {
    AtomicReference<String> wireLength = new AtomicReference<>();
    AggregatedHttpResponse response =
        client
            .get(path)
            .peekHeaders(headers -> wireLength.set(headers.get("content-length")))
            .aggregate()
            .join();
    assertThat(response.status().code()).isEqualTo(200);
    assertThat(response.contentUtf8()).isEqualTo(expected);
    assertThat(wireLength.get()).isEqualTo(Integer.toString(expected.length()));
  }

  private static class NonPublicResponse extends Response {}

  private static class SameLengthRedeclaration extends HttpServlet {
    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response)
        throws IOException {
      response.setContentType("text/html");
      int length = SNIPPET_REPLACEMENT_TEXT.length();
      response.setContentLength(length - SNIPPET.length());
      response.getWriter().write("<head>");
      switch (request.getParameter("setter")) {
        case "setHeader":
          response.setHeader("Content-Length", Integer.toString(length));
          break;
        case "addHeader":
          response.addHeader("Content-Length", Integer.toString(length));
          break;
        case "setIntHeader":
          response.setIntHeader("Content-Length", length);
          break;
        case "addIntHeader":
          response.addIntHeader("Content-Length", length);
          break;
        default:
          response.setContentLengthLong(length);
      }
      response.resetBuffer();
      response.getWriter().write(SNIPPET_REPLACEMENT_TEXT);
      response.getWriter().flush();
    }
  }
}
