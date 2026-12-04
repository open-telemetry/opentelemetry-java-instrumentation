/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v3_0.snippet;

import static io.opentelemetry.javaagent.instrumentation.servlet.v3_0.snippet.ServletOutputStreamInjectionState.initializeInjectionStateIfNeeded;
import static java.util.logging.Level.FINE;

import io.opentelemetry.javaagent.bootstrap.servlet.InjectionState;
import io.opentelemetry.javaagent.bootstrap.servlet.ResponseBodyState;
import io.opentelemetry.javaagent.bootstrap.servlet.SnippetInjectingResponseWrapper;
import io.opentelemetry.javaagent.bootstrap.servlet.StreamStates;
import io.opentelemetry.javaagent.instrumentation.servlet.common.snippet.SnippetInjectingPrintWriter;
import io.opentelemetry.javaagent.instrumentation.servlet.v3_0.Servlet3ResponseBodyAdvice;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.logging.Logger;
import javax.annotation.Nullable;
import javax.servlet.ServletOutputStream;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpServletResponseWrapper;

/**
 * Notes on Content-Length: the snippet length is only added to the content length when injection
 * occurs and the content length was set previously.
 *
 * <p>If the Content-Length is set after snippet injection occurs (either for the first time or is
 * set again for some reason), we intentionally do not add the snippet length, because the
 * application server may be making that call at the end of a request when it sees the request has
 * not been submitted, in which case it is likely using the real length of content that has been
 * written, including the snippet length.
 */
public class Servlet3SnippetInjectingResponseWrapper extends HttpServletResponseWrapper
    implements SnippetInjectingResponseWrapper {

  private static final Logger logger =
      Logger.getLogger(Servlet3SnippetInjectingResponseWrapper.class.getName());

  public static final String FAKE_SNIPPET_HEADER = "FAKE_SNIPPET_HEADER";

  private static final int UNSET = -1;
  private static final String STREAM_STATE_ATTRIBUTE =
      Servlet3SnippetInjectingResponseWrapper.class.getName() + ".streamState";

  // this is for Servlet 3.1 support
  @Nullable
  private static final MethodHandle setContentLengthLongHandler = findSetContentLengthLongMethod();

  private final String snippet;
  private final int snippetLength;

  private final HttpServletRequest request;
  @Nullable private final ResponseBodyState body;
  private long contentLength = UNSET;

  @Nullable private SnippetInjectingPrintWriter snippetInjectingPrintWriter = null;
  @Nullable private PrintWriter delegateWriter;

  public Servlet3SnippetInjectingResponseWrapper(
      HttpServletRequest request, HttpServletResponse response, String snippet) {
    super(response);
    this.request = request;
    this.snippet = snippet;
    snippetLength = snippet.length();
    body = Servlet3ResponseBodyAdvice.bind(request, response);
  }

  @Override
  public boolean containsHeader(String name) {
    // this function is overridden in order to make sure the response is wrapped
    // but not wrapped twice
    // we don't use req.setAttribute
    // because async requests pass down their attributes, but don't pass down our wrapped response
    // and so we would see the presence of the attribute and think the response was already wrapped
    // when it really is not
    // see also https://docs.oracle.com/javaee/7/api/javax/servlet/AsyncContext.html
    if (FAKE_SNIPPET_HEADER.equals(name)) {
      return true;
    }
    return super.containsHeader(name);
  }

  @Override
  public void setHeader(String name, String value) {
    handleHeader(name, value);
    super.setHeader(name, value);
  }

  @Override
  public void addHeader(String name, String value) {
    handleHeader(name, value);
    super.addHeader(name, value);
  }

  private void handleHeader(String name, String value) {
    if ("Content-Length".equalsIgnoreCase(name)) {
      try {
        contentLength = Long.parseLong(value);
      } catch (NumberFormatException e) {
        logger.log(FINE, "Failed to parse the Content-Length header", e);
      }
    }
  }

  @Override
  public void setIntHeader(String name, int value) {
    if ("Content-Length".equalsIgnoreCase(name)) {
      contentLength = value;
    }
    super.setIntHeader(name, value);
  }

  @Override
  public void addIntHeader(String name, int value) {
    if ("Content-Length".equalsIgnoreCase(name)) {
      contentLength = value;
    }
    super.addIntHeader(name, value);
  }

  @Override
  public void setContentLength(int len) {
    contentLength = len;
    super.setContentLength(len);
  }

  @Nullable
  private static MethodHandle findSetContentLengthLongMethod() {
    try {
      return MethodHandles.lookup()
          .findSpecial(
              HttpServletResponseWrapper.class,
              "setContentLengthLong",
              MethodType.methodType(void.class, long.class),
              SnippetInjectingResponseWrapper.class);
    } catch (NoSuchMethodException | IllegalAccessException ignored) {
      return null;
    }
  }

  // this is for Servlet 3.1 support
  public void setContentLengthLong(long length) throws Throwable {
    contentLength = length;
    if (setContentLengthLongHandler == null) {
      super.setContentLength((int) length);
    } else {
      setContentLengthLongHandler.invokeWithArguments(this, length);
    }
  }

  @Override
  public boolean isContentTypeTextHtml() {
    String contentType = super.getContentType();
    if (contentType == null) {
      contentType = super.getHeader("content-type");
    }
    return contentType != null
        && (contentType.startsWith("text/html") || contentType.startsWith("application/xhtml+xml"));
  }

  @Override
  public boolean isCurrentBinding(OutputStream stream, InjectionState state) {
    StreamStates states = (StreamStates) request.getAttribute(STREAM_STATE_ATTRIBUTE);
    return states != null && states.get(stream) == state;
  }

  @Override
  public ServletOutputStream getOutputStream() throws IOException {
    ServletOutputStream output = super.getOutputStream();
    StreamStates states = (StreamStates) request.getAttribute(STREAM_STATE_ATTRIBUTE);
    if (states == null) {
      states = new StreamStates();
      request.setAttribute(STREAM_STATE_ATTRIBUTE, states);
    }
    InjectionState state = states.get(output);
    if (state == null || state.getWrapper() != this || !state.isCurrentOutput()) {
      state = new InjectionState(this, body, false);
      states.put(output, state);
    }
    initializeInjectionStateIfNeeded(output, state);
    return output;
  }

  @Override
  public PrintWriter getWriter() throws IOException {
    if (body == null && snippetInjectingPrintWriter != null) {
      return snippetInjectingPrintWriter;
    }
    PrintWriter writer = super.getWriter();
    if (snippetInjectingPrintWriter == null
        || writer != delegateWriter
        || !snippetInjectingPrintWriter.isCurrentOutput()) {
      snippetInjectingPrintWriter = new SnippetInjectingPrintWriter(writer, snippet, this, body);
      delegateWriter = writer;
    }
    if (body != null) {
      body.useWriter();
    }
    return snippetInjectingPrintWriter;
  }

  @Override
  public boolean updateContentLengthIfPreviouslySet() {
    long length = injectionContentLength();
    if (length == UNSET) {
      return true;
    }
    if (body != null && body.isJetty()) {
      return length >= 0
          && length <= Long.MAX_VALUE - snippetLength
          && Servlet3ResponseBodyAdvice.adjustJettyLength(
              body, this, length, length + snippetLength);
    }
    if (length < 0 || length > Integer.MAX_VALUE - snippetLength) {
      return false;
    }
    int replacement = (int) length + snippetLength;
    if (body == null) {
      setContentLength(replacement);
      return true;
    }
    return body.getEffectiveLength() == length
        && body.adjustLength(length, replacement, () -> super.setContentLength(replacement));
  }

  private long injectionContentLength() {
    return body != null && (body.isJetty() || body.getBodyGeneration() != 0)
        ? body.getReplacementLength()
        : contentLength;
  }

  @Override
  public boolean isNotSafeToInject() {
    // if content-length was set and response was already committed (headers sent to the client),
    // then it is not safe to inject because the content-length header cannot be updated to account
    // for the snippet length
    return injectionContentLength() != UNSET && isCommitted();
  }
}
