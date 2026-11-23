/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v3_0.snippet;

import static io.opentelemetry.javaagent.instrumentation.servlet.v3_0.snippet.ServletOutputStreamInjectionState.initializeInjectionStateIfNeeded;
import static java.util.logging.Level.FINE;

import io.opentelemetry.javaagent.bootstrap.servlet.InjectionState;
import io.opentelemetry.javaagent.bootstrap.servlet.InjectionState.StreamState;
import io.opentelemetry.javaagent.bootstrap.servlet.SnippetInjectingResponseWrapper;
import io.opentelemetry.javaagent.bootstrap.servlet.StreamStates;
import io.opentelemetry.javaagent.instrumentation.servlet.common.snippet.SnippetInjectingPrintWriter;
import io.opentelemetry.javaagent.instrumentation.servlet.v3_0.Servlet3ResponseInjectionState;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.logging.Logger;
import javax.annotation.Nullable;
import javax.servlet.DispatcherType;
import javax.servlet.ServletOutputStream;
import javax.servlet.ServletResponse;
import javax.servlet.ServletResponseWrapper;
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

  private static final String STREAM_STATE_ATTRIBUTE =
      Servlet3SnippetInjectingResponseWrapper.class.getName() + ".streamState";
  private static final String STATE_ATTRIBUTE =
      Servlet3SnippetInjectingResponseWrapper.class.getName() + ".state";

  // this is for Servlet 3.1 support
  @Nullable
  private static final MethodHandle setContentLengthLongHandler = findSetContentLengthLongMethod();

  private final String snippet;
  private final int snippetLength;

  private final HttpServletRequest request;
  private final InjectionState injectionState;

  @Nullable private SnippetInjectingPrintWriter snippetInjectingPrintWriter = null;
  @Nullable private PrintWriter delegatePrintWriter;

  public Servlet3SnippetInjectingResponseWrapper(
      HttpServletRequest request, HttpServletResponse response, String snippet) {
    super(response);
    this.request = request;
    this.snippet = snippet;
    snippetLength = snippet.length();
    Object previous = request.getAttribute(STATE_ATTRIBUTE);
    boolean errorDispatch = request.getDispatcherType() == DispatcherType.ERROR;
    if (previous instanceof InjectionState
        && !errorDispatch
        && previous == Servlet3ResponseInjectionState.get(unwrapResponse(response))) {
      injectionState = (InjectionState) previous;
      injectionState.setWrapper(this);
    } else {
      if (errorDispatch && previous instanceof InjectionState) {
        StreamStates states = (StreamStates) request.getAttribute(STREAM_STATE_ATTRIBUTE);
        if (states != null) {
          states.discard((InjectionState) previous);
        }
      }
      // Request attributes survive async dispatch and are cleared when the container recycles it.
      injectionState = new InjectionState(this);
      request.setAttribute(STATE_ATTRIBUTE, injectionState);
    }
    Servlet3ResponseInjectionState.set(response, injectionState);
  }

  public static void beginForward(HttpServletRequest request) {
    Object state = request.getAttribute(STATE_ATTRIBUTE);
    if (state instanceof InjectionState) {
      ((InjectionState) state).beginForward();
    }
  }

  public static void resetForForward(HttpServletRequest request) {
    Object state = request.getAttribute(STATE_ATTRIBUTE);
    if (state instanceof InjectionState) {
      ((InjectionState) state).resetForForward();
    }
  }

  public static void finishForward(HttpServletRequest request, boolean successful) {
    Object state = request.getAttribute(STATE_ATTRIBUTE);
    if (state instanceof InjectionState) {
      ((InjectionState) state).finishForward(successful);
    }
  }

  private static ServletResponse unwrapResponse(ServletResponse response) {
    while (response instanceof ServletResponseWrapper) {
      response = ((ServletResponseWrapper) response).getResponse();
    }
    return response;
  }

  public InjectionState getInjectionState() {
    return injectionState;
  }

  @Override
  public void resetBuffer() {
    boolean ignoredIncludeReset = isCurrentIncludeResponse();
    if (ignoredIncludeReset) {
      injectionState.beginIgnoredIncludeReset();
    }
    try {
      super.resetBuffer();
    } finally {
      if (ignoredIncludeReset) {
        injectionState.endIgnoredIncludeReset();
      }
    }
    if (!ignoredIncludeReset) {
      injectionState.resetBuffer();
    }
  }

  @Override
  public void reset() {
    boolean ignoredIncludeReset = isCurrentIncludeResponse();
    if (ignoredIncludeReset) {
      injectionState.beginIgnoredIncludeReset();
    }
    try {
      super.reset();
    } finally {
      if (ignoredIncludeReset) {
        injectionState.endIgnoredIncludeReset();
      }
    }
    if (!ignoredIncludeReset) {
      injectionState.reset();
      snippetInjectingPrintWriter = null;
      delegatePrintWriter = null;
    }
  }

  private boolean isCurrentIncludeResponse() {
    return request != null
        && request.getDispatcherType() == DispatcherType.INCLUDE
        && injectionState.getWrapper() == this;
  }

  @Override
  public boolean containsHeader(String name) {
    // this function is overridden in order to make sure the response is wrapped
    // but not wrapped twice
    // The request attribute tracks body state, not whether this response is wrapped:
    // async dispatch preserves attributes but may pass down the original response.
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
        injectionState.setContentLength(Long.parseLong(value));
      } catch (NumberFormatException e) {
        logger.log(FINE, "Failed to parse the Content-Length header", e);
      }
    }
  }

  @Override
  public void setIntHeader(String name, int value) {
    if ("Content-Length".equalsIgnoreCase(name)) {
      injectionState.setContentLength(value);
    }
    super.setIntHeader(name, value);
  }

  @Override
  public void addIntHeader(String name, int value) {
    if ("Content-Length".equalsIgnoreCase(name)) {
      injectionState.setContentLength(value);
    }
    super.addIntHeader(name, value);
  }

  @Override
  public void setContentLength(int len) {
    injectionState.setContentLength(len);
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
    injectionState.setContentLength(length);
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
  public boolean isCurrentBinding(OutputStream stream, StreamState state) {
    StreamStates states = (StreamStates) request.getAttribute(STREAM_STATE_ATTRIBUTE);
    return states != null && states.get(stream) == state;
  }

  @Override
  public boolean isCurrentRequest() {
    return request.getAttribute(STATE_ATTRIBUTE) == injectionState;
  }

  @Override
  public ServletOutputStream getOutputStream() throws IOException {
    ServletOutputStream output = super.getOutputStream();
    StreamStates states = (StreamStates) request.getAttribute(STREAM_STATE_ATTRIBUTE);
    if (states == null) {
      states = new StreamStates();
      request.setAttribute(STREAM_STATE_ATTRIBUTE, states);
    }
    initializeInjectionStateIfNeeded(output, states.getOrCreate(output, injectionState));
    return output;
  }

  @Override
  public PrintWriter getWriter() throws IOException {
    PrintWriter writer = super.getWriter();
    if (snippetInjectingPrintWriter == null || writer != delegatePrintWriter) {
      snippetInjectingPrintWriter =
          new SnippetInjectingPrintWriter(writer, snippet, injectionState);
      delegatePrintWriter = writer;
    }
    injectionState.useWriter();
    return snippetInjectingPrintWriter;
  }

  @Override
  public void updateContentLengthIfPreviouslySet() {
    if (injectionState.hasContentLength()) {
      setContentLength((int) injectionState.getContentLength() + snippetLength);
      injectionState.markContentLengthAdjusted();
    }
  }

  @Override
  public void resetContentLengthIfPreviouslyAdjusted() {
    if (injectionState.isContentLengthAdjusted()) {
      setContentLength((int) injectionState.getContentLength() - snippetLength);
    }
  }

  @Override
  public boolean isNotSafeToInject() {
    // if content-length was set and response was already committed (headers sent to the client),
    // then it is not safe to inject because the content-length header cannot be updated to account
    // for the snippet length
    return injectionState.hasContentLength() && isCommitted();
  }
}
