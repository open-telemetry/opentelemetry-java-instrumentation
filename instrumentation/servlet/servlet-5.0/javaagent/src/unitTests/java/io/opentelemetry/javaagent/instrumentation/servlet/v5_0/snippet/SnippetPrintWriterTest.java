/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v5_0.snippet;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SnippetPrintWriterTest {

  @Test
  void testInjectToTextHtml() throws IOException {
    String snippet = "\n  <script type=\"text/javascript\"> Test </script>";
    String html = TestUtil.readFileAsString("beforeSnippetInjection.html");

    InMemoryHttpServletResponse response = createInMemoryHttpServletResponse("text/html");
    Servlet5SnippetInjectingResponseWrapper responseWrapper =
        wrap(response, snippet);

    responseWrapper.getWriter().write(html);
    responseWrapper.getWriter().flush();

    String expectedHtml = TestUtil.readFileAsString("afterSnippetInjection.html");
    assertThat(response.getStringContent()).isEqualTo(expectedHtml);
  }

  @Test
  void testInjectToChineseTextHtml() throws IOException {
    String snippet = "\n  <script type=\"text/javascript\"> Test </script>";
    String html = TestUtil.readFileAsString("beforeSnippetInjectionChinese.html");

    InMemoryHttpServletResponse response = createInMemoryHttpServletResponse("text/html");
    Servlet5SnippetInjectingResponseWrapper responseWrapper =
        wrap(response, snippet);

    responseWrapper.getWriter().write(html);
    responseWrapper.getWriter().flush();

    String expectedHtml = TestUtil.readFileAsString("afterSnippetInjectionChinese.html");
    assertThat(response.getStringContent()).isEqualTo(expectedHtml);
  }

  @Test
  void shouldNotInjectToTextHtml() throws IOException {
    String snippet = "\n  <script type=\"text/javascript\"> Test </script>";
    String html = TestUtil.readFileAsString("beforeSnippetInjection.html");

    InMemoryHttpServletResponse response = createInMemoryHttpServletResponse("not/text");

    Servlet5SnippetInjectingResponseWrapper responseWrapper =
        wrap(response, snippet);

    responseWrapper.getWriter().write(html);
    responseWrapper.getWriter().flush();

    assertThat(response.getStringContent()).isEqualTo(html);
  }

  @Test
  void testWriteInt() throws IOException {
    String snippet = "\n  <script type=\"text/javascript\"> Test </script>";
    String html = TestUtil.readFileAsString("beforeSnippetInjection.html");

    InMemoryHttpServletResponse response = createInMemoryHttpServletResponse("text/html");
    Servlet5SnippetInjectingResponseWrapper responseWrapper =
        wrap(response, snippet);

    byte[] originalBytes = html.getBytes(UTF_8);
    for (byte originalByte : originalBytes) {
      responseWrapper.getWriter().write(originalByte);
    }
    responseWrapper.getWriter().flush();

    String expectedHtml = TestUtil.readFileAsString("afterSnippetInjection.html");
    assertThat(response.getStringContent()).isEqualTo(expectedHtml);
  }

  @Test
  void testWriteCharArray() throws IOException {
    String snippet = "\n  <script type=\"text/javascript\"> Test </script>";
    String html = TestUtil.readFileAsString("beforeSnippetInjectionChinese.html");

    InMemoryHttpServletResponse response = createInMemoryHttpServletResponse("text/html");
    Servlet5SnippetInjectingResponseWrapper responseWrapper =
        wrap(response, snippet);

    char[] originalChars = html.toCharArray();
    responseWrapper.getWriter().write(originalChars, 0, originalChars.length);
    responseWrapper.getWriter().flush();

    String expectedHtml = TestUtil.readFileAsString("afterSnippetInjectionChinese.html");
    assertThat(response.getStringContent()).isEqualTo(expectedHtml);
  }

  @Test
  void testWriteWithOffset() throws IOException {
    String snippet = "\n  <script type=\"text/javascript\"> Test </script>";
    String html = TestUtil.readFileAsString("beforeSnippetInjectionChinese.html");
    String extraBuffer = "this buffer should not be print out";
    html = extraBuffer + html;

    InMemoryHttpServletResponse response = createInMemoryHttpServletResponse("text/html");
    Servlet5SnippetInjectingResponseWrapper responseWrapper =
        wrap(response, snippet);

    responseWrapper
        .getWriter()
        .write(html, extraBuffer.length(), html.length() - extraBuffer.length());
    responseWrapper.getWriter().flush();

    String expectedHtml = TestUtil.readFileAsString("afterSnippetInjectionChinese.html");
    assertThat(response.getStringContent()).isEqualTo(expectedHtml);
  }

  @Test
  void testInjectToTextHtmlWithOtherHeadStyle() throws IOException {
    String snippet = "\n  <script type=\"text/javascript\"> Test </script>";
    String html = TestUtil.readFileAsString("beforeSnippetInjectionWithOtherHeadStyle.html");

    InMemoryHttpServletResponse response = createInMemoryHttpServletResponse("text/html");
    Servlet5SnippetInjectingResponseWrapper responseWrapper =
        wrap(response, snippet);

    responseWrapper.getWriter().write(html);
    responseWrapper.getWriter().flush();

    String expectedHtml = TestUtil.readFileAsString("afterSnippetInjectionWithOtherHeadStyle.html");
    assertThat(response.getStringContent()).isEqualTo(expectedHtml);
  }

  private static Servlet5SnippetInjectingResponseWrapper wrap(
      InMemoryHttpServletResponse response, String snippet) {
    HttpServletRequest request = mock(HttpServletRequest.class);
    Map<String, Object> attributes = new HashMap<>();
    when(request.getAttribute(anyString()))
        .thenAnswer(invocation -> attributes.get(invocation.getArgument(0)));
    doAnswer(
            invocation -> {
              attributes.put(invocation.getArgument(0), invocation.getArgument(1));
              return null;
            })
        .when(request)
        .setAttribute(anyString(), any());
    return new Servlet5SnippetInjectingResponseWrapper(request, response, snippet);
  }

  private static InMemoryHttpServletResponse createInMemoryHttpServletResponse(String contentType) {
    HttpServletResponse response = mock(HttpServletResponse.class);
    when(response.getContentType()).thenReturn(contentType);
    when(response.getStatus()).thenReturn(200);
    when(response.containsHeader("content-type")).thenReturn(true);
    return new InMemoryHttpServletResponse(response);
  }

  private static class InMemoryHttpServletResponse extends HttpServletResponseWrapper {

    private final StringWriter stringWriter = new StringWriter();
    private final PrintWriter printWriter = new PrintWriter(stringWriter);

    InMemoryHttpServletResponse(HttpServletResponse delegate) {
      super(delegate);
    }

    @Override
    public PrintWriter getWriter() {
      return printWriter;
    }

    String getStringContent() {
      printWriter.flush();
      return stringWriter.toString();
    }
  }
}
