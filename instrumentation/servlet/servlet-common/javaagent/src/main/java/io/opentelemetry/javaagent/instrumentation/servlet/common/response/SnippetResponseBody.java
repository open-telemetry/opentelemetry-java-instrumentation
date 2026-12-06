/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.common.response;

import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;
import io.opentelemetry.javaagent.bootstrap.servlet.ResponseBodyState;
import javax.annotation.Nullable;

public final class SnippetResponseBody {
  private static final ScopedThreadValue<Dispatch> currentDispatch = new ScopedThreadValue<>();

  public static Dispatch beginDispatch(@Nullable ResponseBodyState state, boolean forward) {
    Dispatch dispatch = new Dispatch(state, forward);
    dispatch.previous = currentDispatch.set(dispatch);
    return dispatch;
  }

  public static void endDispatch(Dispatch dispatch) {
    currentDispatch.restore(dispatch.previous);
  }

  public static boolean isInclude(ResponseBodyState state) {
    Dispatch dispatch = currentDispatch.get();
    return dispatch != null && !dispatch.forward && dispatch.state == state;
  }

  public static void observeForward(ResponseBodyState state) {
    Dispatch dispatch = currentDispatch.get();
    if (dispatch == null || !dispatch.forward || dispatch.state != state || dispatch.observed) {
      return;
    }
    // A target invocation proves that forward passed its committed-response check. A public
    // reset may already have exposed the discard before the target was entered.
    if (dispatch.generation == state.getBodyGeneration()) {
      state.discardBody(false, false, true);
    } else {
      state.clearOutputMode();
    }
    for (Dispatch enclosing = dispatch; enclosing != null; enclosing = enclosing.previous) {
      if (enclosing.forward && enclosing.state == state) {
        enclosing.observed = true;
      }
    }
  }

  public static final class Dispatch {
    @Nullable private final ResponseBodyState state;
    private final boolean forward;
    private final long generation;
    @Nullable private Dispatch previous;
    private boolean observed;

    private Dispatch(@Nullable ResponseBodyState state, boolean forward) {
      this.state = state;
      this.forward = forward;
      generation = state == null ? 0 : state.getBodyGeneration();
    }
  }

  private SnippetResponseBody() {}
}
