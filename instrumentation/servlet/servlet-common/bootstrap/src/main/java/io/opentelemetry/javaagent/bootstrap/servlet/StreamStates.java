/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.servlet;

import io.opentelemetry.javaagent.bootstrap.servlet.InjectionState.StreamState;
import java.io.OutputStream;
import java.util.IdentityHashMap;
import javax.annotation.Nullable;

public final class StreamStates {
  // A servlet can still write to the original stream after an async dispatch,
  // even if it gets a new one. Keep the snippet injection state for both.
  private final IdentityHashMap<OutputStream, StreamState> states = new IdentityHashMap<>();

  public StreamState getOrCreate(OutputStream stream, InjectionState bodyState) {
    StreamState state = states.get(stream);
    if (state == null || state.getBodyState() != bodyState) {
      state = new StreamState(bodyState);
      states.put(stream, state);
    }
    return state;
  }

  @Nullable
  public StreamState get(OutputStream stream) {
    return states.get(stream);
  }

  public void discard(InjectionState bodyState) {
    states.values().removeIf(state -> state.getBodyState() == bodyState);
  }

  // only used by tests
  public int size() {
    return states.size();
  }
}
