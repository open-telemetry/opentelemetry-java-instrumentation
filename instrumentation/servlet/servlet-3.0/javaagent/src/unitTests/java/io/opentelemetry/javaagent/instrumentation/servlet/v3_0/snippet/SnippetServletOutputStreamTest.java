/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v3_0.snippet;

import static io.opentelemetry.javaagent.instrumentation.servlet.v3_0.snippet.TestUtil.readFileAsBytes;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.javaagent.bootstrap.servlet.InjectionState.StreamState;
import io.opentelemetry.javaagent.instrumentation.servlet.common.snippet.OutputStreamSnippetInjectionHelper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.Arrays;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javax.servlet.ServletOutputStream;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class SnippetServletOutputStreamTest {

  private static Stream<Arguments> wholeBufferInjectionCases() {
    return Stream.of(
        argumentSet("ascii head tag", "beforeSnippetInjection.html", "afterSnippetInjection.html"),
        argumentSet(
            "non-ascii (chinese) body content",
            "beforeSnippetInjectionChinese.html",
            "afterSnippetInjectionChinese.html"),
        argumentSet(
            "alternative <head> attribute style",
            "beforeSnippetInjectionWithOtherHeadStyle.html",
            "afterSnippetInjectionWithOtherHeadStyle.html"));
  }

  @ParameterizedTest
  @MethodSource("wholeBufferInjectionCases")
  void injectsSnippetForSingleWrite(String beforeResource, String afterResource)
      throws IOException {
    String snippet = "\n  <script type=\"text/javascript\"> Test </script>";
    byte[] html = readFileAsBytes(beforeResource);

    StreamState obj = createInjectionStateForTesting(snippet, UTF_8);
    InMemoryServletOutputStream out = new InMemoryServletOutputStream();

    Supplier<String> stringSupplier = () -> snippet;
    OutputStreamSnippetInjectionHelper helper =
        new OutputStreamSnippetInjectionHelper(stringSupplier);
    boolean injected = helper.handleWrite(obj, out, html, 0, html.length);
    assertThat(obj.getHeadTagBytesSeen()).isEqualTo(-1);
    assertThat(injected).isTrue();

    byte[] expectedHtml = readFileAsBytes(afterResource);
    assertThat(out.getBytes()).isEqualTo(expectedHtml);
  }

  @Test
  void testInjectionForStringWithoutHeadTag() throws IOException {
    String snippet = "\n  <script type=\"text/javascript\"> Test </script>";
    byte[] html = readFileAsBytes("htmlWithoutHeadTag.html");

    StreamState obj = createInjectionStateForTesting(snippet, UTF_8);
    InMemoryServletOutputStream out = new InMemoryServletOutputStream();
    Supplier<String> stringSupplier = () -> snippet;
    OutputStreamSnippetInjectionHelper helper =
        new OutputStreamSnippetInjectionHelper(stringSupplier);
    boolean injected = helper.handleWrite(obj, out, html, 0, html.length);

    assertThat(injected).isFalse();
    assertThat(obj.getHeadTagBytesSeen()).isEqualTo(0);
    assertThat(out.getBytes()).isEmpty();
  }

  @Test
  void testHeadTagSplitAcrossTwoWrites() throws IOException {
    String snippet = "\n  <script type=\"text/javascript\"> Test </script>";
    String htmlFirstPart = "<!DOCTYPE html>\n<html lang=\"en\">\n<he";
    byte[] htmlFirstPartBytes = htmlFirstPart.getBytes(UTF_8);

    StreamState obj = createInjectionStateForTesting(snippet, UTF_8);
    InMemoryServletOutputStream out = new InMemoryServletOutputStream();

    Supplier<String> stringSupplier = () -> snippet;
    OutputStreamSnippetInjectionHelper helper =
        new OutputStreamSnippetInjectionHelper(stringSupplier);
    boolean injected =
        helper.handleWrite(obj, out, htmlFirstPartBytes, 0, htmlFirstPartBytes.length);

    assertThat(injected).isFalse();
    assertThat(obj.getHeadTagBytesSeen()).isEqualTo(3);
    assertThat(out.getBytes()).isEmpty();

    String htmlSecondPart =
        "ad>\n"
            + "  <meta charset=\"UTF-8\">\n"
            + "  <title>Title</title>\n"
            + "</head>\n"
            + "<body>\n"
            + "\n"
            + "</body>\n"
            + "</html>";
    byte[] htmlSecondPartBytes = htmlSecondPart.getBytes(UTF_8);
    injected = helper.handleWrite(obj, out, htmlSecondPartBytes, 0, htmlSecondPartBytes.length);

    assertThat(injected).isTrue();
    assertThat(obj.getHeadTagBytesSeen()).isEqualTo(-1);

    String expectedSecondPart =
        "ad>\n"
            + "  <script type=\"text/javascript\"> Test </script>\n"
            + "  <meta charset=\"UTF-8\">\n"
            + "  <title>Title</title>\n"
            + "</head>\n"
            + "<body>\n"
            + "\n"
            + "</body>\n"
            + "</html>";
    assertThat(out.getBytes()).isEqualTo(expectedSecondPart.getBytes(UTF_8));
  }

  @Test
  void testInjectionWhenWritingSliceFromLargerBuffer() throws IOException {
    String snippet = "\n  <script type=\"text/javascript\"> Test </script>";
    byte[] html = readFileAsBytes("beforeSnippetInjection.html");

    StreamState obj = createInjectionStateForTesting(snippet, UTF_8);
    InMemoryServletOutputStream out = new InMemoryServletOutputStream();

    Supplier<String> stringSupplier = () -> snippet;
    OutputStreamSnippetInjectionHelper helper =
        new OutputStreamSnippetInjectionHelper(stringSupplier);

    // Simulate repeated write(byte[], off, len) calls that reuse a larger backing buffer.
    int offset = 16;
    int chunkSize = 8;
    byte[] writeBuffer = new byte[offset + chunkSize];
    Arrays.fill(writeBuffer, (byte) 'x');

    boolean injected = false;
    for (int sourceOffset = 0; sourceOffset < html.length; sourceOffset += chunkSize) {
      int chunkLength = Math.min(chunkSize, html.length - sourceOffset);
      System.arraycopy(html, sourceOffset, writeBuffer, offset, chunkLength);
      boolean handled = helper.handleWrite(obj, out, writeBuffer, offset, chunkLength);
      injected |= handled;
      if (!handled) {
        out.write(writeBuffer, offset, chunkLength);
      }
    }

    assertThat(obj.getHeadTagBytesSeen()).isEqualTo(-1);
    assertThat(injected).isTrue();

    byte[] expectedHtml = readFileAsBytes("afterSnippetInjection.html");
    assertThat(out.getBytes()).isEqualTo(expectedHtml);
  }

  private static StreamState createInjectionStateForTesting(String snippet, Charset charset) {
    HttpServletResponse response = mock(HttpServletResponse.class);
    when(response.getContentType()).thenReturn("text/html");
    when(response.isCommitted()).thenReturn(false);
    when(response.getCharacterEncoding()).thenReturn(charset.name());
    Servlet3SnippetInjectingResponseWrapper wrapper =
        new Servlet3SnippetInjectingResponseWrapper(
            mock(HttpServletRequest.class), response, snippet);
    return new StreamState(wrapper.getInjectionState());
  }

  private static class InMemoryServletOutputStream extends ServletOutputStream {

    private final ByteArrayOutputStream baos = new ByteArrayOutputStream();

    @Override
    public void write(int b) {
      baos.write(b);
    }

    byte[] getBytes() {
      return baos.toByteArray();
    }
  }
}
