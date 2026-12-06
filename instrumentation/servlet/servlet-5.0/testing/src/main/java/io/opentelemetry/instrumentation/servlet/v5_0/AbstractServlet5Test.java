/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.servlet.v5_0;

import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.AUTH_REQUIRED;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.CAPTURE_HEADERS;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.CAPTURE_PARAMETERS;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.ERROR;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.EXCEPTION;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.INDEXED_CHILD;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.NOT_FOUND;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.QUERY_PARAM;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.REDIRECT;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.SUCCESS;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.api.internal.HttpConstants;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpServerTest;
import io.opentelemetry.instrumentation.testing.junit.http.HttpServerTestOptions;
import io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint;
import io.opentelemetry.javaagent.bootstrap.servlet.ExperimentalSnippetHolder;
import io.opentelemetry.sdk.testing.assertj.SpanDataAssert;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.testing.internal.armeria.common.AggregatedHttpRequest;
import io.opentelemetry.testing.internal.armeria.common.AggregatedHttpResponse;
import io.opentelemetry.testing.internal.armeria.common.HttpMethod;
import jakarta.servlet.Servlet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

public abstract class AbstractServlet5Test<SERVER, CONTEXT> extends AbstractHttpServerTest<SERVER> {

  private static final boolean REQUEST_PARAMETER_CAPTURE_ENABLED =
      System.getProperty("otel.instrumentation.servlet.experimental.request-parameters.included")
              != null
          || System.getProperty(
                  "otel.instrumentation.servlet.experimental.request-parameters.excluded")
              != null;

  @RegisterExtension
  private static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  public static final ServerEndpoint HTML_PRINT_WRITER =
      new ServerEndpoint(
          "HTML_PRINT_WRITER",
          "htmlPrintWriter",
          200,
          "<!DOCTYPE html>\n"
              + "<html lang=\"en\">\n"
              + "<head>\n"
              + "  <meta charset=\"UTF-8\">\n"
              + "  <title>Title</title>\n"
              + "</head>\n"
              + "<body>\n"
              + "<p>test works</p>\n"
              + "</body>\n"
              + "</html>");
  public static final ServerEndpoint HTML_SERVLET_OUTPUT_STREAM =
      new ServerEndpoint(
          "HTML_SERVLET_OUTPUT_STREAM",
          "htmlServletOutputStream",
          200,
          "<!DOCTYPE html>\n"
              + "<html lang=\"en\">\n"
              + "<head>\n"
              + "  <meta charset=\"UTF-8\">\n"
              + "  <title>Title</title>\n"
              + "</head>\n"
              + "<body>\n"
              + "<p>test works</p>\n"
              + "</body>\n"
              + "</html>");

  @Override
  protected void configure(HttpServerTestOptions options) {
    super.configure(options);
    options.setTestCaptureRequestParameters(true);
    options.setExpectCapturedRequestParameters(!isAgentTest() || REQUEST_PARAMETER_CAPTURE_ENABLED);
    if (isAgentTest()) {
      options.setHasResponseCustomizer(e -> true);
      options.setHasResponseSpan(this::hasResponseSpan);
    }
  }

  protected boolean isAgentTest() {
    return true;
  }

  protected void assertSnippetBodyReplacement(String operation) {
    assertSnippetBodyReplacement(operation, false);
  }

  protected void assertSnippetBodyReplacement(String operation, boolean declaredLength) {
    assumeTrue(isAgentTest());
    String snippet = "<!-- snippet -->";
    ExperimentalSnippetHolder.setSnippet(snippet);
    cleanup.deferCleanup(() -> ExperimentalSnippetHolder.setSnippet(""));
    ServerEndpoint endpoint =
        new ServerEndpoint(
            "SNIPPET_REPLACEMENT",
            "snippetReplacement?operation=" + operation + "&declaredLength=" + declaredLength,
            200,
            "");
    AggregatedHttpResponse response = client.execute(request(endpoint, "GET")).aggregate().join();
    assertThat(response.status().code()).isEqualTo(200);
    String html = HTML_SERVLET_OUTPUT_STREAM.getBody();
    if ("rejectedForward".equals(operation) || "ignoredIncludeReset".equals(operation)) {
      assertThat(response.contentUtf8()).isEqualTo("<head>" + snippet + "discard me" + html);
    } else {
      String expected =
          "sameLength".equals(operation) ? TestServlet5.SNIPPET_REPLACEMENT_TEXT : html;
      if ("partialResetBuffer".equals(operation)) {
        expected = "ad>" + expected;
      }
      String injected = expected.replace("<head>", "<head>" + snippet);
      if (declaredLength) {
        assertThat(response.headers().get("X-Test-Length-Present")).isEqualTo("true");
        String readable = response.headers().get("X-Test-Length-Readable");
        assertThat(readable).isIn("true", "false");
        assertThat(response.contentUtf8()).isEqualTo(expected);
        assertThat(response.headers().contentLength()).isEqualTo(expected.length());
      } else {
        if ("includeReset".equals(operation)) {
          String observed = response.headers().get("X-Test-Reset-Observed");
          assertThat(observed).isIn("true", "false");
          if ("true".equals(observed)) {
            assertThat(response.contentUtf8()).isEqualTo(injected);
          } else {
            assertThat(response.contentUtf8()).isIn(expected, injected);
          }
        } else {
          assertThat(response.contentUtf8()).isEqualTo(injected);
        }
        if ("sameLength".equals(operation)) {
          assertThat(response.headers().contentLength()).isEqualTo(expected.length());
        }
      }
    }
    testing().waitForTraces(1);
  }

  protected void assertAmbiguousIncludeReset() {
    assumeTrue(isAgentTest());
    String snippet = "<!-- snippet -->";
    ExperimentalSnippetHolder.setSnippet(snippet);
    cleanup.deferCleanup(() -> ExperimentalSnippetHolder.setSnippet(""));
    ServerEndpoint endpoint =
        new ServerEndpoint(
            "AMBIGUOUS_INCLUDE_RESET",
            "snippetReplacement?operation=ambiguousIncludeReset",
            200,
            "");
    AggregatedHttpResponse response = client.execute(request(endpoint, "GET")).aggregate().join();
    assertThat(response.status().code()).isEqualTo(200);
    assertThat(response.headers().get("X-Test-Content-Type-Cleared")).isEqualTo("true");
    assertThat(response.contentUtf8()).isEqualTo("ad>");
    testing().waitForTraces(1);
  }

  protected boolean hasResponseSpan(ServerEndpoint endpoint) {
    return endpoint.equals(REDIRECT) || (endpoint.equals(ERROR) && errorEndpointUsesSendError());
  }

  public abstract Class<? extends Servlet> servlet();

  public abstract void addServlet(CONTEXT context, String path, Class<? extends Servlet> servlet)
      throws Exception;

  protected void setupServlets(CONTEXT context) throws Exception {
    Class<? extends Servlet> servlet = servlet();

    addServlet(context, SUCCESS.getPath(), servlet);
    addServlet(context, QUERY_PARAM.getPath(), servlet);
    addServlet(context, ERROR.getPath(), servlet);
    addServlet(context, EXCEPTION.getPath(), servlet);
    addServlet(context, REDIRECT.getPath(), servlet);
    addServlet(context, AUTH_REQUIRED.getPath(), servlet);
    addServlet(context, INDEXED_CHILD.getPath(), servlet);
    addServlet(context, CAPTURE_HEADERS.getPath(), servlet);
    addServlet(context, CAPTURE_PARAMETERS.getPath(), servlet);
    addServlet(context, HTML_PRINT_WRITER.getPath(), servlet);
    addServlet(context, HTML_SERVLET_OUTPUT_STREAM.getPath(), servlet);
  }

  @Override
  public String expectedHttpRoute(ServerEndpoint endpoint, String method) {
    // no need to compute route if we're not expecting it
    if (!hasHttpRouteAttribute(endpoint) || !isAgentTest()) {
      return null;
    }

    if (method.equals(HttpConstants._OTHER)) {
      return getContextPath() + endpoint.getPath();
    }

    if (NOT_FOUND.equals(endpoint)) {
      return getContextPath() + "/*";
    } else {
      return super.expectedHttpRoute(endpoint, method);
    }
  }

  public boolean errorEndpointUsesSendError() {
    return true;
  }

  @Override
  protected SpanDataAssert assertResponseSpan(
      SpanDataAssert span, SpanData parentSpan, String method, ServerEndpoint endpoint) {
    switch (endpoint.name()) {
      case "REDIRECT":
        SpanDataAssert spanDataAssert =
            span.satisfies(spanData -> assertThat(spanData.getName()).matches(".*\\.sendRedirect"))
                .hasKind(SpanKind.INTERNAL);
        if (assertParentOnRedirect()) {
          return spanDataAssert.hasParent(parentSpan);
        }
        return spanDataAssert;
      case "ERROR":
        return span.satisfies(spanData -> assertThat(spanData.getName()).matches(".*\\.sendError"))
            .hasKind(SpanKind.INTERNAL)
            .hasParent(parentSpan);
      default:
        break;
    }
    return span;
  }

  protected boolean assertParentOnRedirect() {
    return true;
  }

  @Test
  void snippetInjectionWithServletOutputStream() {
    assumeTrue(isAgentTest());

    ExperimentalSnippetHolder.setSnippet(
        "\n  <script type=\"text/javascript\"> Test Test</script>");
    cleanup.deferCleanup(() -> ExperimentalSnippetHolder.setSnippet(""));

    AggregatedHttpRequest request = snippetRequest(HTML_SERVLET_OUTPUT_STREAM, false, false);
    AggregatedHttpResponse response = client.execute(request).aggregate().join();

    assertThat(response.status().code()).isEqualTo(HTML_SERVLET_OUTPUT_STREAM.getStatus());
    String result =
        "<!DOCTYPE html>\n"
            + "<html lang=\"en\">\n"
            + "<head>\n"
            + "  <script type=\"text/javascript\"> Test Test</script>\n"
            + "  <meta charset=\"UTF-8\">\n"
            + "  <title>Title</title>\n"
            + "</head>\n"
            + "<body>\n"
            + "<p>test works</p>\n"
            + "</body>\n"
            + "</html>";
    assertThat(response.contentUtf8()).isEqualTo(result);
    assertOptionalContentLength(response, result.length());

    String expectedRoute = expectedHttpRoute(HTML_SERVLET_OUTPUT_STREAM, "GET");
    testing()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                span ->
                    span.hasName("GET" + (expectedRoute != null ? " " + expectedRoute : ""))
                        .hasKind(SpanKind.SERVER)
                        .hasNoParent(),
                span ->
                    span.hasName("controller")
                        .hasKind(SpanKind.INTERNAL)
                        .hasParent(trace.getSpan(0))));
  }

  @Test
  void snippetInjectionWithPrintWriter() {
    assumeTrue(isAgentTest());

    ExperimentalSnippetHolder.setSnippet("\n  <script type=\"text/javascript\"> Test </script>");
    cleanup.deferCleanup(() -> ExperimentalSnippetHolder.setSnippet(""));

    AggregatedHttpRequest request = snippetRequest(HTML_PRINT_WRITER, false, false);
    AggregatedHttpResponse response = client.execute(request).aggregate().join();

    assertThat(response.status().code()).isEqualTo(HTML_PRINT_WRITER.getStatus());
    String result =
        "<!DOCTYPE html>\n"
            + "<html lang=\"en\">\n"
            + "<head>\n"
            + "  <script type=\"text/javascript\"> Test </script>\n"
            + "  <meta charset=\"UTF-8\">\n"
            + "  <title>Title</title>\n"
            + "</head>\n"
            + "<body>\n"
            + "<p>test works</p>\n"
            + "</body>\n"
            + "</html>";

    assertThat(response.contentUtf8()).isEqualTo(result);
    assertOptionalContentLength(response, result.length());

    String expectedRoute = expectedHttpRoute(HTML_PRINT_WRITER, "GET");
    testing()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                span ->
                    span.hasName("GET" + (expectedRoute != null ? " " + expectedRoute : ""))
                        .hasKind(SpanKind.SERVER)
                        .hasNoParent(),
                span ->
                    span.hasName("controller")
                        .hasKind(SpanKind.INTERNAL)
                        .hasParent(trace.getSpan(0))));
  }

  @Test
  void snippetInjectionWithLateContentTypeServletOutputStream() {
    assumeTrue(isAgentTest());
    assumeTrue(servlet() == TestServlet5.Sync.class);

    assertLateContentTypeSnippetInjection(HTML_SERVLET_OUTPUT_STREAM);
  }

  @Test
  void snippetInjectionWithLateContentTypePrintWriter() {
    assumeTrue(isAgentTest());
    assumeTrue(servlet() == TestServlet5.Sync.class);

    assertLateContentTypeSnippetInjection(HTML_PRINT_WRITER);
  }

  private void assertLateContentTypeSnippetInjection(ServerEndpoint endpoint) {
    String snippet = "\n  <script type=\"text/javascript\"> Test Test</script>";
    ExperimentalSnippetHolder.setSnippet(snippet);
    cleanup.deferCleanup(() -> ExperimentalSnippetHolder.setSnippet(""));

    AggregatedHttpRequest request = snippetRequest(endpoint, false, true);
    AggregatedHttpResponse response = client.execute(request).aggregate().join();

    String result = "<head>" + snippet + "late content type</head>";
    assertThat(response.status().code()).isEqualTo(endpoint.getStatus());
    assertThat(response.contentUtf8()).isEqualTo(result);
    assertOptionalContentLength(response, result.length());

    String expectedRoute = expectedHttpRoute(endpoint, "GET");
    testing()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                span ->
                    span.hasName("GET" + (expectedRoute != null ? " " + expectedRoute : ""))
                        .hasKind(SpanKind.SERVER)
                        .hasNoParent(),
                span ->
                    span.hasName("controller")
                        .hasKind(SpanKind.INTERNAL)
                        .hasParent(trace.getSpan(0))));
  }

  @ParameterizedTest
  @CsvSource({"false,false", "false,true", "true,false", "true,true"})
  void snippetDoesNotChangeDeclaredLength(boolean writer, boolean lateContentType) {
    assumeTrue(isAgentTest());
    assumeTrue(!lateContentType || servlet() == TestServlet5.Sync.class);
    String snippet = "<!-- snippet -->";
    ExperimentalSnippetHolder.setSnippet(snippet);
    cleanup.deferCleanup(() -> ExperimentalSnippetHolder.setSnippet(""));

    ServerEndpoint endpoint = writer ? HTML_PRINT_WRITER : HTML_SERVLET_OUTPUT_STREAM;
    AggregatedHttpResponse response =
        client.execute(snippetRequest(endpoint, true, lateContentType)).aggregate().join();
    testing().waitForTraces(1);
    // Included servlets cannot declare response headers.
    String declared = response.headers().get("X-Test-Declared-Length");
    assumeTrue(declared != null);
    assertThat(declared).isEqualTo("true");
    String body = lateContentType ? "<head>late content type</head>" : endpoint.getBody();
    assertThat(response.status().code()).isEqualTo(endpoint.getStatus());
    assertThat(response.contentUtf8()).isEqualTo(body);
    assertThat(response.headers().contentLength()).isEqualTo(body.length());
  }

  private AggregatedHttpRequest snippetRequest(
      ServerEndpoint endpoint, boolean declaredLength, boolean lateContentType) {
    String mode = declaredLength ? "declared" : "absent";
    return AggregatedHttpRequest.of(
        HttpMethod.GET,
        resolveAddress(endpoint, "h1c://")
            + "?snippetContentLength="
            + mode
            + "&lateContentType="
            + lateContentType);
  }

  private static void assertOptionalContentLength(AggregatedHttpResponse response, int length) {
    if (response.headers().contentLength() >= 0) {
      assertThat(response.headers().contentLength()).isEqualTo(length);
    }
  }
}
