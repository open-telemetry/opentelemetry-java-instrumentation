/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v3_0.snippet;

import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.bootstrap.servlet.InjectionState.StreamState;
import java.lang.ref.WeakReference;
import javax.annotation.Nullable;
import javax.servlet.ServletOutputStream;

public class ServletOutputStreamInjectionState {
  // The fallback map has weak stream keys and strong values, so a strong StreamState could
  // reach its stream through the response wrapper and keep the key alive. The request attribute
  // strongly owns the state for the request lifetime, including async writes.
  private static final VirtualField<ServletOutputStream, WeakReference<StreamState>>
      INJECTION_STATE = VirtualField.find(ServletOutputStream.class, WeakReference.class);

  public static void initializeInjectionStateIfNeeded(
      ServletOutputStream servletOutputStream, StreamState state) {
    WeakReference<StreamState> reference = INJECTION_STATE.get(servletOutputStream);
    if (reference != null && reference.get() == state) {
      return;
    }
    INJECTION_STATE.set(servletOutputStream, new WeakReference<>(state));
  }

  @Nullable
  public static StreamState getInjectionState(ServletOutputStream servletOutputStream) {
    WeakReference<StreamState> reference = INJECTION_STATE.get(servletOutputStream);
    if (reference == null) {
      return null;
    }
    StreamState state = reference.get();
    if (state == null
        || (!state.isHeadTagWritten() && !state.isCurrentBinding(servletOutputStream))) {
      INJECTION_STATE.set(servletOutputStream, null);
      return null;
    }
    return state;
  }

  private ServletOutputStreamInjectionState() {}
}
