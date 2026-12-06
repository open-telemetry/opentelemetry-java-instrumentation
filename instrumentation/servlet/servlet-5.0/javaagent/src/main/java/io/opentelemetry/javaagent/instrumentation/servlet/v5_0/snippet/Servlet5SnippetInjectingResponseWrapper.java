/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v5_0.snippet;

import static io.opentelemetry.javaagent.instrumentation.servlet.v5_0.snippet.ServletOutputStreamInjectionState.initializeInjectionStateIfNeeded;

import io.opentelemetry.javaagent.bootstrap.servlet.InjectionState;
import io.opentelemetry.javaagent.bootstrap.servlet.ResponseBodyState;
import io.opentelemetry.javaagent.bootstrap.servlet.SnippetInjectingResponseWrapper;
import io.opentelemetry.javaagent.bootstrap.servlet.StreamStates;
import io.opentelemetry.javaagent.instrumentation.servlet.common.snippet.SnippetInjectingPrintWriter;
import io.opentelemetry.javaagent.instrumentation.servlet.v5_0.Servlet5ResponseBodyAdvice;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import javax.annotation.Nullable;

public class Servlet5SnippetInjectingResponseWrapper extends HttpServletResponseWrapper
    implements SnippetInjectingResponseWrapper {

  public static final String FAKE_SNIPPET_HEADER = "FAKE_SNIPPET_HEADER";

  private static final String STREAM_STATE_ATTRIBUTE =
      Servlet5SnippetInjectingResponseWrapper.class.getName() + ".streamState";
  private final String snippet;

  private final HttpServletRequest request;
  @Nullable private final ResponseBodyState body;

  @Nullable private SnippetInjectingPrintWriter snippetInjectingPrintWriter = null;
  @Nullable private PrintWriter delegateWriter;

  public Servlet5SnippetInjectingResponseWrapper(
      HttpServletRequest request, HttpServletResponse response, String snippet) {
    super(response);
    this.request = request;
    this.snippet = snippet;
    body = Servlet5ResponseBodyAdvice.bind(request, response);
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
  public ServletOutputStream getOutputStream() throws IOException {
    ServletOutputStream output = super.getOutputStream();
    if (body != null) {
      body.useStream();
    }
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
  public boolean updateContentLengthIfPreviouslySet() {
    return !Servlet5ResponseBodyAdvice.hasContentLength(this);
  }

  @Override
  public boolean isNotSafeToInject() {
    // A public getter may not expose a declared length, and a later rollback may be ignored.
    // Never adjust an existing length unless its ownership and restoration are verifiable.
    return Servlet5ResponseBodyAdvice.hasContentLength(this);
  }
}
