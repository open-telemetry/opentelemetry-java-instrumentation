/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.servlet.v5_0;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.javaagent.bootstrap.servlet.ExperimentalSnippetHolder;
import io.opentelemetry.testing.internal.armeria.client.WebClient;
import io.opentelemetry.testing.internal.armeria.common.AggregatedHttpResponse;
import jakarta.servlet.AsyncContext;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import java.io.IOException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

public abstract class AbstractJettySnippetAppendTest {
  private static final String SNIPPET = "<!-- snippet -->";
  private static final String HEAD = "<head>";
  private static final String TAIL = "<title>included</title></head>";
  private static final String HTML = HEAD + TAIL;
  private static final String INJECTED = HEAD + SNIPPET + TAIL;
  private static final String REPLACEMENT = "replacement body without a head tag";
  private static final String PADDING = "xxxxxxxxxxxxxxxx";
  private static final String LONGER_REPLACEMENT = REPLACEMENT + " longer than the old length";
  private static final String INCLUDE_LENGTH = "org.eclipse.jetty.server.include.cOnTeNt-LeNgTh";

  @RegisterExtension
  protected static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  private WebClient client;

  protected abstract int startServer(HttpServlet servlet) throws Exception;

  protected abstract void stopServer() throws Exception;

  @BeforeEach
  void setUp() throws Exception {
    ExperimentalSnippetHolder.setSnippet(SNIPPET);
    client = WebClient.of("http://localhost:" + startServer(new AppendServlet()));
  }

  @AfterEach
  void tearDown() throws Exception {
    try {
      stopServer();
    } finally {
      ExperimentalSnippetHolder.setSnippet("");
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"writer", "stream"})
  void splitHeadAfterRawLengthChangeAndAsyncInclude(String output) {
    assertFixed("/split?output=" + output, INJECTED);
  }

  @Test
  void secondHeadAfterAsyncIncludeDoesNotInjectAgain() {
    assertFixed("/duplicate", HEAD + SNIPPET + HTML);
  }

  @ParameterizedTest
  @ValueSource(strings = {"header", "setter"})
  void rawLengthRemovalAfterPartialWrite(String setter) {
    AggregatedHttpResponse response = get("/clear?setter=" + setter, INJECTED);
    assertThat(response.headers().get("content-length"))
        .isIn((String) null, Integer.toString(INJECTED.length()));
  }

  @Test
  void committedChunkedResponseStillInjectsAcrossDispatch() {
    assertThat(get("/committed", INJECTED).headers().get("content-length")).isNull();
  }

  @Test
  void committedFixedLengthResponseDoesNotInjectAcrossDispatch() {
    assertFixed("/committed?length=fixed", HTML);
  }

  @ParameterizedTest
  @ValueSource(strings = {"prefixed", "raw", "ordinary", "setInt", "addInt", "remove", "native"})
  void includeLengthDeclarationsAndNativeReset(String setter) {
    switch (setter) {
      case "native":
        assertFixed("/reset?setter=native", INJECTED);
        break;
      case "remove":
        get("/reset?setter=remove", LONGER_REPLACEMENT);
        break;
      default:
        assertIncludeLengthRedeclaration(setter, setter.equals("prefixed") || setter.equals("raw"));
    }
  }

  protected final void assertIncludeLengthRedeclaration(String setter, boolean accepted) {
    assertFixed(
        "/reset?setter=" + setter + "&pad=" + accepted,
        accepted ? REPLACEMENT + PADDING : REPLACEMENT);
  }

  protected final void assertIgnoredIncludeReset() {
    assertFixed("/split?output=writer&reset=true", INJECTED);
  }

  @ParameterizedTest
  @ValueSource(strings = {"ignore", "change"})
  void doesNotWriteSnippetWhenWrappedLengthUpdateFails(String update) {
    assertFixed("/refused?update=" + update, HTML);
  }

  private void assertFixed(String path, String expected) {
    assertThat(get(path, expected).headers().get("content-length"))
        .isEqualTo(Integer.toString(expected.getBytes(UTF_8).length));
  }

  private AggregatedHttpResponse get(String path, String expected) {
    AggregatedHttpResponse response = client.get(path).aggregate().join();
    assertThat(response.status().code()).isEqualTo(200);
    assertThat(response.contentUtf8()).isEqualTo(expected);
    return response;
  }

  private static class AppendServlet extends HttpServlet {
    private static final long serialVersionUID = 1L;
    private static final String SCENARIO = "scenario";

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
        throws IOException, ServletException {
      if (request.getDispatcherType() == DispatcherType.INCLUDE) {
        writeIncludedContent(request, response);
        return;
      }
      if (request.getDispatcherType() == DispatcherType.ASYNC) {
        if ("/include".equals(request.getServletPath())) {
          AsyncContext include = request.startAsync();
          request.getRequestDispatcher("/included").include(request, include.getResponse());
          include.complete();
        } else {
          response.getWriter().write("ad>" + TAIL);
        }
        return;
      }

      String scenario = request.getServletPath();
      request.setAttribute(SCENARIO, scenario);
      response.setContentType("text/html;charset=UTF-8");
      switch (scenario) {
        case "/split":
          response.setContentLength(1000);
          if ("stream".equals(request.getParameter("output"))) {
            response.getOutputStream().write("<h".getBytes(UTF_8));
          } else {
            response.getWriter().write("<h");
          }
          AsyncContext split = request.startAsync();
          ((HttpServletResponse) split.getResponse())
              .setHeader("Content-Length", Integer.toString(HTML.length()));
          split.dispatch("/include");
          return;
        case "/duplicate":
          response.setContentLength(HEAD.length() + HTML.length());
          response.getOutputStream().write(HEAD.getBytes(UTF_8));
          request.startAsync().dispatch("/include");
          return;
        case "/clear":
          response.setContentLength(1000);
          response.getWriter().write("<he");
          AsyncContext clear = request.startAsync();
          HttpServletResponse raw = (HttpServletResponse) clear.getResponse();
          if ("header".equals(request.getParameter("setter"))) {
            raw.setHeader("Content-Length", null);
          } else {
            raw.setContentLength(-1);
          }
          clear.dispatch("/tail");
          return;
        case "/committed":
          if ("fixed".equals(request.getParameter("length"))) {
            response.setContentLength(HTML.length());
          }
          response.getWriter().write("<he");
          response.flushBuffer();
          request.startAsync().dispatch("/tail");
          return;
        case "/refused":
          response.setContentLength(HTML.length());
          response.getWriter().write("<h");
          AsyncContext async = request.startAsync();
          request
              .getRequestDispatcher("/included")
              .include(
                  request,
                  new RefusingResponse(
                      (HttpServletResponse) async.getResponse(),
                      "change".equals(request.getParameter("update"))));
          async.complete();
          return;
        case "/reset":
          String setter = request.getParameter("setter");
          response.setContentLength(setter.equals("native") ? HTML.length() : REPLACEMENT.length());
          response.getWriter().write("<head>old");
          AsyncContext reset = request.startAsync();
          HttpServletResponse original = (HttpServletResponse) reset.getResponse();
          request.setAttribute("original", original);
          if (setter.equals("raw")) {
            original.setContentLengthLong(Long.parseLong(original.getHeader("Content-Length")));
          } else {
            request.getRequestDispatcher("/included").include(request, original);
          }
          if (!setter.equals("native")) {
            original.resetBuffer();
            String replacement = REPLACEMENT;
            if (Boolean.parseBoolean(request.getParameter("pad"))) {
              replacement += PADDING;
            } else if (setter.equals("remove")) {
              replacement = LONGER_REPLACEMENT;
            }
            response.getWriter().write(replacement);
          }
          reset.complete();
          return;
        default:
          throw new ServletException("Unexpected scenario: " + scenario);
      }
    }

    private static void writeIncludedContent(
        HttpServletRequest request, HttpServletResponse response) throws IOException {
      String scenario = (String) request.getAttribute(SCENARIO);
      switch (scenario) {
        case "/reset":
          HttpServletResponse original = (HttpServletResponse) request.getAttribute("original");
          switch (request.getParameter("setter")) {
            case "native":
              original.resetBuffer();
              response.getWriter().write(HTML);
              break;
            case "ordinary":
              response.setHeader("Content-Length", original.getHeader("Content-Length"));
              break;
            case "prefixed":
              response.setHeader(INCLUDE_LENGTH, original.getHeader("Content-Length"));
              break;
            case "addHeader":
              response.addHeader(INCLUDE_LENGTH, original.getHeader("Content-Length"));
              break;
            case "setInt":
              response.setIntHeader(
                  INCLUDE_LENGTH, Integer.parseInt(original.getHeader("Content-Length")));
              break;
            case "addInt":
              response.addIntHeader(
                  INCLUDE_LENGTH, Integer.parseInt(original.getHeader("Content-Length")));
              break;
            case "remove":
              response.setHeader(INCLUDE_LENGTH, null);
              break;
            default:
              throw new IllegalStateException("Unexpected setter");
          }
          return;
        case "/duplicate":
          response.getOutputStream().write(HTML.getBytes(UTF_8));
          return;
        case "/split":
        case "/refused":
          if (Boolean.parseBoolean(request.getParameter("reset"))) {
            response.reset();
          }
          response.setHeader("Content-Length", "1");
          if ("stream".equals(request.getParameter("output"))) {
            ServletOutputStream output = response.getOutputStream();
            output.write('e');
            output.write(("ad>" + TAIL).getBytes(UTF_8));
          } else {
            response.getWriter().write("ead>" + TAIL);
          }
          return;
        default:
          throw new IllegalStateException("Unexpected include: " + scenario);
      }
    }
  }

  private static class RefusingResponse extends HttpServletResponseWrapper {
    private final boolean change;

    private RefusingResponse(HttpServletResponse response, boolean change) {
      super(response);
      this.change = change;
    }

    @Override
    public void setContentLength(int length) {
      if (change) {
        super.setContentLength(HEAD.length() + 1);
      }
    }

    @Override
    public void setHeader(String name, String value) {
      if (change) {
        super.setHeader(name, Integer.toString(HEAD.length() + 1));
      }
    }
  }
}
