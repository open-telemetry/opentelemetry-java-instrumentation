/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v3_0;

import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.bootstrap.servlet.ResponseBodyState;
import io.opentelemetry.javaagent.instrumentation.servlet.common.response.SnippetResponseBody;
import java.lang.ref.WeakReference;
import javax.annotation.Nullable;
import javax.servlet.ServletResponse;
import javax.servlet.ServletResponseWrapper;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import net.bytebuddy.asm.Advice;

@SuppressWarnings("unused")
public final class Servlet3ResponseBodyAdvice {
  private static final String ATTRIBUTE = Servlet3ResponseBodyAdvice.class.getName() + ".body";
  private static final VirtualField<HttpServletResponse, WeakReference<ResponseBodyState>> BODY =
      VirtualField.find(HttpServletResponse.class, WeakReference.class, "snippetResponseBody");

  @Nullable
  public static ResponseBodyState bind(
      @Nullable HttpServletRequest request, HttpServletResponse response) {
    ServletResponse delegate = unwrap(response);
    if (request == null
        || !(delegate instanceof HttpServletResponse)
        || !SnippetResponseBody.isSupportedResponse(delegate)) {
      return null;
    }
    HttpServletResponse nativeResponse = (HttpServletResponse) delegate;
    ResponseBodyState state = get(nativeResponse);
    if (state == null || request.getAttribute(ATTRIBUTE) != state) {
      boolean jetty = SnippetResponseBody.isJettyResponse(nativeResponse);
      state = new ResponseBodyState(body -> request.getAttribute(ATTRIBUTE) == body, jetty);
      if (jetty) {
        state.setEffectiveLengthReader(
            () -> SnippetResponseBody.parseLength(nativeResponse.getHeader("Content-Length")));
      }
      request.setAttribute(ATTRIBUTE, state);
      // The request owns the state. The response can be recycled independently of it.
      BODY.set(nativeResponse, new WeakReference<>(state));
    }
    return state;
  }

  public static boolean adjustJettyLength(
      ResponseBodyState state, HttpServletResponse response, long length, long replacement) {
    HttpServletResponse nativeResponse = (HttpServletResponse) unwrap(response);
    boolean adjusted =
        state.adjustLength(
            length,
            replacement,
            () ->
                SnippetResponseBody.setJettyLength(
                    nativeResponse, replacement, response::setContentLength, response::setHeader));
    if (!adjusted && state.getEffectiveLength() != length) {
      SnippetResponseBody.setJettyLength(
          nativeResponse, length, nativeResponse::setContentLength, nativeResponse::setHeader);
    }
    return adjusted;
  }

  public static boolean adjustTomcatLength(
      ResponseBodyState state, HttpServletResponse response, long length, long replacement) {
    ServletResponse delegate = response;
    while (SnippetResponseBody.isTomcatIncludeResponse(delegate)) {
      delegate = ((ServletResponseWrapper) delegate).getResponse();
    }
    // Only skip Tomcat's include wrappers, which deliberately ignore response setters.
    HttpServletResponse target =
        SnippetResponseBody.isTomcatFacade(delegate) ? (HttpServletResponse) delegate : response;
    return state.adjustLength(
        length,
        replacement,
        () ->
            SnippetResponseBody.setTomcatLength(
                replacement, target::setContentLength, target::setHeader));
  }

  private static ServletResponse unwrap(ServletResponse response) {
    while (response instanceof ServletResponseWrapper) {
      response = ((ServletResponseWrapper) response).getResponse();
    }
    return response;
  }

  @Nullable
  private static ResponseBodyState get(@Nullable HttpServletResponse response) {
    if (response == null) {
      return null;
    }
    WeakReference<ResponseBodyState> reference = BODY.get(response);
    ResponseBodyState state = reference == null ? null : reference.get();
    return state != null && state.isCurrentRequest() ? state : null;
  }

  public static class JettyReset {
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.This HttpServletResponse response, @Advice.Origin("#m") String method) {
      ResponseBodyState state = get(response);
      if (state != null && !response.isCommitted()) {
        boolean resetHeaders = "reset".equals(method) || "resetContent".equals(method);
        state.discard(
            !"resetBuffer".equals(method),
            resetHeaders,
            resetHeaders,
            length ->
                SnippetResponseBody.setJettyLength(
                    response, length, response::setContentLength, response::setHeader));
      }
    }

    private JettyReset() {}
  }

  public static class JettyLength {
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.This HttpServletResponse response,
        @Advice.Origin("#m") String method,
        @Advice.Argument(0) Object nameOrLength,
        @Advice.Argument(value = 1, optional = true) @Nullable Object value) {
      ResponseBodyState state = get(response);
      if (state != null && !response.isCommitted()) {
        SnippetResponseBody.recordJettyLength(state, response, method, nameOrLength, value);
      }
    }

    private JettyLength() {}
  }

  public static class TomcatReset {
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.This HttpServletResponse response,
        @Advice.FieldValue("facade") @Nullable HttpServletResponse facade,
        @Advice.FieldValue("coyoteResponse") Object coyoteResponse,
        @Advice.FieldValue("included") boolean included,
        @Advice.Origin("#m") String method,
        @Advice.Argument(value = 0, optional = true) boolean resetOutput) {
      ResponseBodyState state = get(facade);
      boolean reset = "reset".equals(method);
      if (state != null && !(reset && included)) {
        SnippetResponseBody.bindTomcatLengthReader(state, coyoteResponse);
        state.discard(
            reset || resetOutput,
            reset || resetOutput,
            reset,
            length ->
                SnippetResponseBody.setTomcatLength(
                    length, response::setContentLength, response::setHeader));
      }
    }

    private TomcatReset() {}
  }

  public static class TomcatOutput {
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.FieldValue("facade") @Nullable HttpServletResponse facade,
        @Advice.FieldValue("coyoteResponse") Object coyoteResponse) {
      ResponseBodyState state = get(facade);
      if (state != null) {
        SnippetResponseBody.bindTomcatLengthReader(state, coyoteResponse);
      }
    }

    private TomcatOutput() {}
  }

  public static class TomcatLength {
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.This HttpServletResponse response,
        @Advice.FieldValue("facade") @Nullable HttpServletResponse facade,
        @Advice.FieldValue("coyoteResponse") Object coyoteResponse,
        @Advice.FieldValue("included") boolean included,
        @Advice.Argument(0) Object nameOrLength,
        @Advice.Argument(value = 1, optional = true) @Nullable Object value) {
      ResponseBodyState state = get(facade);
      if (state != null && !included && !response.isCommitted()) {
        SnippetResponseBody.recordTomcatLength(state, coyoteResponse, nameOrLength, value);
      }
    }

    private TomcatLength() {}
  }

  private Servlet3ResponseBodyAdvice() {}
}
