/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.internal;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;
import javax.annotation.Nullable;

/**
 * Coordination for application API scopes owned by an executing asynchronous task.
 *
 * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
 * at any time.
 */
public final class ContextScopeBridge {
  private static final ScopedThreadValue<ScopeOwner> currentOwner = new ScopedThreadValue<>();

  @Nullable
  public static Scope attach(Context context) {
    ScopeOwner owner = currentOwner.get();
    return owner == null ? null : owner.attach(context);
  }

  @Nullable
  public static ScopeOwner currentOwner() {
    return currentOwner.get();
  }

  @Nullable
  public static ScopeOwner activate(@Nullable ScopeOwner owner) {
    return currentOwner.set(owner);
  }

  public static void restore(@Nullable ScopeOwner previous) {
    currentOwner.restore(previous);
  }

  /**
   * Owns the logical lifetime of an application API scope.
   *
   * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
   * at any time.
   */
  public interface ScopeOwner {
    Scope attach(Context context);
  }

  private ContextScopeBridge() {}
}
