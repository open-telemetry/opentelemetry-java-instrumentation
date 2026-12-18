/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.rmi;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;
import java.rmi.Remote;
import java.rmi.server.RemoteCall;
import javax.annotation.Nullable;

@SuppressWarnings("deprecation") // The JDK uses RemoteCall for both dispatch paths.
public final class RmiServerDispatch {
  private static final ScopedThreadValue<RmiServerDispatch> current = new ScopedThreadValue<>();

  @Nullable private final Context parent;
  @Nullable private RemoteCall call;
  @Nullable private Remote target;
  private boolean inputReleased;

  private RmiServerDispatch(@Nullable Context parent, RemoteCall call) {
    this.parent = parent;
    this.call = call;
  }

  @Nullable
  public static RmiServerDispatch enter(@Nullable Context parent, RemoteCall call) {
    return current.set(new RmiServerDispatch(parent, call));
  }

  public static void exit(@Nullable RmiServerDispatch previous) {
    current.restore(previous);
  }

  public static void setTarget(Remote target, RemoteCall call) {
    RmiServerDispatch dispatch = current.get();
    if (dispatch != null && dispatch.call == call) {
      dispatch.target = target;
    }
  }

  public static void inputReleased(RemoteCall call) {
    RmiServerDispatch dispatch = current.get();
    if (dispatch != null && dispatch.call == call && dispatch.target != null) {
      dispatch.inputReleased = true;
    }
  }

  public static void disarm(RemoteCall call) {
    RmiServerDispatch dispatch = current.get();
    if (dispatch != null && dispatch.call == call) {
      dispatch.clear();
    }
  }

  public static void disarm() {
    RmiServerDispatch dispatch = current.get();
    if (dispatch != null) {
      dispatch.clear();
    }
  }

  private void clear() {
    call = null;
    target = null;
    inputReleased = false;
  }

  @Nullable
  public static RmiServerDispatch take(Remote target) {
    RmiServerDispatch dispatch = current.get();
    if (dispatch == null || !dispatch.inputReleased || dispatch.target != target) {
      return null;
    }
    // Calls made by the remote method are local, including calls on the same target.
    dispatch.clear();
    return dispatch;
  }

  public Context parentContext() {
    return parent == null ? Context.current() : parent;
  }
}
