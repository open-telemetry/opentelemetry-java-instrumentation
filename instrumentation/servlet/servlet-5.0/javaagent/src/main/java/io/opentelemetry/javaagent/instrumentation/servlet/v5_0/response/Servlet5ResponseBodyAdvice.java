/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v5_0.response;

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
    boolean includeWrapper = false;
    ServletResponse delegate = response;
    while (delegate instanceof ServletResponseWrapper) {
      String name = delegate.getClass().getName();
      includeWrapper |=
          name.equals("org.eclipse.jetty.ee10.servlet.Dispatcher$IncludeResponse")
              || name.equals(
                  "org.eclipse.jetty.ee10.servlet.CrossContextDispatcher$IncludeResponse");
      delegate = ((ServletResponseWrapper) delegate).getResponse();
    }
    HttpServletResponse nativeResponse = (HttpServletResponse) delegate;
    boolean useIncludeHeader = includeWrapper;
    boolean adjusted =
        state.adjustLength(
            length,
            replacement,
            () ->
                SnippetResponseBody.setJettyLength(
                    nativeResponse,
                    replacement,
                    response::setContentLength,
                    response::setHeader,
                    useIncludeHeader));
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
      state.discard(
          !"resetBuffer".equals(method),
          resetHeaders,
          resetHeaders,
          length ->
              SnippetResponseBody.setJettyLength(
                  response, length, response::setContentLength, response::setHeader));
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
            reset || resetOutput, reset || resetOutput, reset, response::setContentLengthLong);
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
