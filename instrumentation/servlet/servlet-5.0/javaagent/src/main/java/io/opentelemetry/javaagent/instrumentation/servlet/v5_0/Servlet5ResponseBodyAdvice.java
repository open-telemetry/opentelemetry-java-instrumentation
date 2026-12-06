/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v5_0;

import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.bootstrap.servlet.ResponseBodyState;
import io.opentelemetry.javaagent.instrumentation.servlet.common.response.SnippetResponseBody;
import jakarta.servlet.DispatcherType;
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
    HttpServletResponse original = unwrap(response);
    if (request == null || original == null) {
      return null;
    }
    ResponseBodyState state = get(original);
    if (state == null || request.getAttribute(ATTRIBUTE) != state) {
      state = new ResponseBodyState(body -> request.getAttribute(ATTRIBUTE) == body);
      request.setAttribute(ATTRIBUTE, state);
      if (request.getAttribute(ATTRIBUTE) != state) {
        return null;
      }
      // The request owns the state. The response can be recycled independently of it.
      BODY.set(original, new WeakReference<>(state));
    }
    return state;
  }

  public static void observeForward(HttpServletRequest request, HttpServletResponse response) {
    if (request.getDispatcherType() != DispatcherType.FORWARD) {
      return;
    }
    ResponseBodyState state = get(unwrap(response));
    if (state != null && request.getAttribute(ATTRIBUTE) == state) {
      SnippetResponseBody.observeForward(state);
    }
  }

  public static boolean hasContentLength(HttpServletResponse response) {
    HttpServletResponse original = unwrap(response);
    return original == null
        || response.containsHeader("Content-Length")
        || response.getHeader("Content-Length") != null
        || original.containsHeader("Content-Length")
        || original.getHeader("Content-Length") != null;
  }

  @Nullable
  private static HttpServletResponse unwrap(ServletResponse response) {
    while (response instanceof ServletResponseWrapper) {
      response = ((ServletResponseWrapper) response).getResponse();
    }
    return response instanceof HttpServletResponse ? (HttpServletResponse) response : null;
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

  @SuppressWarnings("unused")
  public static class Reset {
    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static String onEnter(
        @Advice.This HttpServletResponse response, @Advice.Origin("#m") String method) {
      ResponseBodyState state = get(response);
      if (state != null && "reset".equals(method) && SnippetResponseBody.isInclude(state)) {
        return response.getContentType();
      }
      return null;
    }

    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.This HttpServletResponse response,
        @Advice.Origin("#m") String method,
        @Advice.Enter @Nullable String contentType) {
      ResponseBodyState state = get(response);
      if (state == null || response.isCommitted()) {
        return;
      }
      boolean reset = "reset".equals(method);
      // Some responses ignore reset in an include. Only treat it as a discard when a
      // public response property confirms that the reset actually took effect.
      if (reset
          && SnippetResponseBody.isInclude(state)
          && (contentType == null || response.getContentType() != null)) {
        if (contentType == null) {
          state.suspendInjection();
        }
        return;
      }
      state.discardBody(reset, reset, false);
    }

    private Reset() {}
  }

  @SuppressWarnings("unused")
  public static class Dispatch {
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static SnippetResponseBody.Dispatch onEnter(
        @Advice.Argument(1) ServletResponse response, @Advice.Origin("#m") String method) {
      return SnippetResponseBody.beginDispatch(get(unwrap(response)), "forward".equals(method));
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(@Advice.Enter @Nullable SnippetResponseBody.Dispatch dispatch) {
      if (dispatch != null) {
        SnippetResponseBody.endDispatch(dispatch);
      }
    }

    private Dispatch() {}
  }

  private Servlet5ResponseBodyAdvice() {}
}
