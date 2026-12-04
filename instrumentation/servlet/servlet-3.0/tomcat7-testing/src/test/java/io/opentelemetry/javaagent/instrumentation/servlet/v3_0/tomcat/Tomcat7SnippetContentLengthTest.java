/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v3_0.tomcat;

import static io.opentelemetry.instrumentation.servlet.v3_0.AbstractServlet3Test.HTML_PRINT_WRITER;
import static io.opentelemetry.instrumentation.servlet.v3_0.AbstractServlet3Test.HTML_SERVLET_OUTPUT_STREAM;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.instrumentation.servlet.v3_0.TestServlet3;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.javaagent.bootstrap.servlet.ExperimentalSnippetHolder;
import io.opentelemetry.testing.internal.armeria.client.WebClient;
import io.opentelemetry.testing.internal.armeria.common.AggregatedHttpResponse;
import java.io.File;
import java.util.concurrent.atomic.AtomicReference;
import javax.annotation.Nullable;
import org.apache.catalina.Context;
import org.apache.catalina.LifecycleException;
import org.apache.catalina.startup.Tomcat;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

class Tomcat7SnippetContentLengthTest {
  private static final String SNIPPET = "<script>tomcat7</script>";

  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @TempDir private static File tempDir;

  private static Tomcat tomcat;
  private static WebClient client;

  @BeforeAll
  static void startServer() throws Exception {
    tomcat = new Tomcat();
    tomcat.setBaseDir(tempDir.getAbsolutePath());
    tomcat.setPort(0);
    Context context = tomcat.addContext("", tempDir.getAbsolutePath());
    Tomcat.addServlet(context, "sync", new TestServlet3.Sync());
    context.addServletMapping("/htmlPrintWriter", "sync");
    context.addServletMapping("/htmlServletOutputStream", "sync");
    Tomcat.addServlet(context, "include", new TestServlet3.SnippetAsyncIncludeSplitHead())
        .setAsyncSupported(true);
    context.addServletMapping("/snippetAsyncIncludeSplitHead", "include");
    Tomcat.addServlet(context, "target", new TestServlet3.SnippetIncludeSplitHead());
    context.addServletMapping("/snippetIncludeSplitHead", "target");
    tomcat.start();
    client = WebClient.of("http://localhost:" + tomcat.getConnector().getLocalPort());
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
  void fixedLengthResponsesIncludeSnippetAndCompleteBody() {
    assertFixedLengthResponse(
        "/htmlPrintWriter", HTML_PRINT_WRITER.getBody().replace("<head>", "<head>" + SNIPPET));
    assertFixedLengthResponse(
        "/htmlServletOutputStream",
        HTML_SERVLET_OUTPUT_STREAM.getBody().replace("<head>", "<head>" + SNIPPET));
  }

  @Test
  void rawIncludeCompletesSplitHeadWithoutContentLength() {
    assertResponse(
        "/snippetAsyncIncludeSplitHead",
        "<head>" + SNIPPET + "<title>included</title></head>",
        null);
  }

  @Test
  void fixedLengthIncludeCanAdjustLength() {
    assertFixedLengthResponse(
        "/snippetAsyncIncludeSplitHead?setter=setContentLength&mode=regular",
        "<head>" + SNIPPET + "<title>included</title></head>");
  }

  @Test
  void delegatedIncludeResetRestoresFixedLength() {
    assertFixedLengthResponse(
        "/snippetAsyncIncludeSplitHead?setter=setContentLength&mode=regular&operation=delegatedReset",
        TestServlet3.SNIPPET_REPLACEMENT_TEXT);
  }

  private static void assertFixedLengthResponse(String path, String expected) {
    assertResponse(path, expected, Integer.toString(expected.length()));
  }

  private static void assertResponse(String path, String expected, @Nullable String contentLength) {
    AtomicReference<String> wireLength = new AtomicReference<>();
    AggregatedHttpResponse response =
        client
            .get(path)
            .peekHeaders(headers -> wireLength.set(headers.get("content-length")))
            .aggregate()
            .join();
    assertThat(response.status().code()).isEqualTo(200);
    assertThat(response.contentUtf8()).isEqualTo(expected);
    assertThat(wireLength.get()).isEqualTo(contentLength);
  }
}
