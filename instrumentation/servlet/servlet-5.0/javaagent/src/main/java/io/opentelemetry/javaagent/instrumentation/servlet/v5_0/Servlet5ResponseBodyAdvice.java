/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v5_0;

import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.bootstrap.servlet.ResponseBodyState;
import io.opentelemetry.javaagent.instrumentation.servlet.common.response.SnippetResponseBody;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.ServletResponseWrapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.lang.ref.WeakReference;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;

@SuppressWarnings("unused")
public final class Servlet5ResponseBodyAdvice {
  private static final String ATTRIBUTE = Servlet5ResponseBodyAdvice.class.getName() + ".body";
  private static final VirtualField<HttpServletResponse, WeakReference<ResponseBodyState>> BODY =
      VirtualField.find(HttpServletResponse.class, WeakReference.class, "snippetResponseBody");

  @Nullable
  public static ResponseBodyState bind(
      @Nullable HttpServletRequest request, HttpServletResponse response) {
    ServletResponse delegate = response;
    while (delegate instanceof ServletResponseWrapper) {
      delegate = ((ServletResponseWrapper) delegate).getResponse();
    }
    if (request == null
        || !(delegate instanceof HttpServletResponse)
        || !SnippetResponseBody.isSupportedResponse(delegate)) {
      return null;
    }
    HttpServletResponse nativeResponse = (HttpServletResponse) delegate;
    ResponseBodyState state = get(nativeResponse);
    if (state == null || request.getAttribute(ATTRIBUTE) != state) {
      state = new ResponseBodyState(body -> request.getAttribute(ATTRIBUTE) == body);
      if (SnippetResponseBody.isJettyResponse(nativeResponse)) {
        state.setEffectiveLengthReader(
            () -> SnippetResponseBody.parseLength(nativeResponse.getHeader("Content-Length")));
      }
      request.setAttribute(ATTRIBUTE, state);
      // The request owns the state. The response can be recycled independently of it.
      BODY.set(nativeResponse, new WeakReference<>(state));
    }
    return state;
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
      jettyReset(response, method);
    }

    private JettyReset() {}
  }

  public static class JettyContextReset {
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.FieldValue("_servletApiResponse") HttpServletResponse response,
        @Advice.Origin("#m") String method) {
      jettyReset(response, method);
    }

    private JettyContextReset() {}
  }

  private static void jettyReset(HttpServletResponse response, String method) {
    ResponseBodyState state = get(response);
    if (state != null && !response.isCommitted()) {
      boolean resetHeaders = "reset".equals(method) || "resetContent".equals(method);
      boolean forward = "resetForForward".equals(method) || "fwdReset".equals(method);
      state.discard(
          !"resetBuffer".equals(method) && !forward,
          resetHeaders,
          forward,
          resetHeaders,
          length ->
              SnippetResponseBody.restoreJettyLength(
                  state, response, length, response::setContentLength, response::setHeader));
    }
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
            false,
            reset,
            length -> response.setContentLength((int) length));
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

  private Servlet5ResponseBodyAdvice() {}
}
