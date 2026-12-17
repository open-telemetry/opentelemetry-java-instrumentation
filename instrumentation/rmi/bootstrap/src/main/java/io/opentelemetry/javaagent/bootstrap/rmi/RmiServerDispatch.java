/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.rmi;

import io.opentelemetry.context.Context;
import java.rmi.Remote;
import javax.annotation.Nullable;

public final class RmiServerDispatch {
  private static final ThreadLocal<RmiServerDispatch> current = new ThreadLocal<>();

  @Nullable private Remote target;
  private final Context parentContext;
  @Nullable private final RmiServerDispatch previous;

  private RmiServerDispatch(Remote target, Context parentContext) {
    this.target = target;
    this.parentContext = parentContext;
    this.previous = current.get();
  }

  public static RmiServerDispatch enter(Remote target, Context parentContext) {
    RmiServerDispatch dispatch = new RmiServerDispatch(target, parentContext);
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
  public static Context takeParent(Remote target) {
    RmiServerDispatch dispatch = current.get();
    if (dispatch == null || dispatch.target != target) {
      return null;
    }
    // Calls made by the remote method are local, including calls on the same target.
    dispatch.target = null;
    return dispatch.parentContext;
  }
}
