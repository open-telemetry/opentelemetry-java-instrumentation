/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.servlet;

import java.io.OutputStream;
import java.util.IdentityHashMap;
import javax.annotation.Nullable;

public final class StreamStates {
  // A servlet can still write to the original stream after an async dispatch,
  // even if it gets a new one. Keep the snippet injection state for both.
  private final IdentityHashMap<OutputStream, InjectionState> states = new IdentityHashMap<>();

  public void put(OutputStream stream, InjectionState state) {
    states.put(stream, state);
  }

  @Nullable
  public InjectionState get(OutputStream stream) {
    return states.get(stream);
  }

  // only used by tests
  public int size() {
    return states.size();
  }
}
