/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.rmi;

import java.rmi.Remote;
import javax.annotation.Nullable;

public final class RmiServerDispatch {
  private static final ThreadLocal<RmiServerDispatch> current = new ThreadLocal<>();

  @Nullable private Remote target;
  @Nullable private final ContextPayload payload;
  @Nullable private final RmiServerDispatch previous;

  private RmiServerDispatch(@Nullable ContextPayload payload) {
    this.payload = payload;
    this.previous = current.get();
  }

  public static RmiServerDispatch enter(@Nullable ContextPayload payload) {
    RmiServerDispatch dispatch = new RmiServerDispatch(payload);
    current.set(dispatch);
    return dispatch;
  }

  public void exit() {
    if (previous == null) {
      current.remove();
    } else {
      current.set(previous);
    }
  }

  @Nullable
  public static RmiServerDispatch target(Remote target) {
    RmiServerDispatch dispatch = current.get();
    if (dispatch != null) {
      dispatch.target = target;
    }
    return dispatch;
  }

  public void clearTarget() {
    target = null;
  }

  @Nullable
  public static RmiServerDispatch take(Remote target) {
    RmiServerDispatch dispatch = current.get();
    if (dispatch == null || dispatch.target != target) {
      return null;
    }
    // Calls made by the remote method are local, including calls on the same target.
    dispatch.target = null;
    return dispatch;
  }

  @Nullable
  public ContextPayload payload() {
    return payload;
  }
}
