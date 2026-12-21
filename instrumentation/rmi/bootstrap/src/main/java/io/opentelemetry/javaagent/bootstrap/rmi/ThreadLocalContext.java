/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.rmi;

import io.opentelemetry.context.Context;
import javax.annotation.Nullable;

/**
 * One-shot parent-context handoff between separate RMI calls on the same server thread.
 *
 * <p>{@code ContextDispatcher.dispatch} stores the context from a synthetic payload call. It must
 * survive that dispatch's return so the following application call can consume and remove it through
 * {@link #getAndResetContext()}, either in {@code RemoteServerInstrumentation.PublicMethodAdvice} or
 * Spring RMI's {@code ServerInstrumentation.InvokeMethodAdvice}.
 *
 * <p>There is no explicit failure or abandonment cleanup if dispatch fails after storing the context
 * or neither consumer runs. The value remains until a consumer removes it, a later payload dispatch
 * replaces or clears it, or the server thread terminates.
 */
public final class ThreadLocalContext {
  public static final ThreadLocalContext INSTANCE = new ThreadLocalContext();
  private final ThreadLocal<Context> pendingParentContext;

  private ThreadLocalContext() {
    pendingParentContext = new ThreadLocal<>();
  }

  public void set(@Nullable Context context) {
    if (context == null) {
      pendingParentContext.remove();
    } else {
      pendingParentContext.set(context);
    }
  }

  @Nullable
  public Context getAndResetContext() {
    Context context = pendingParentContext.get();
    pendingParentContext.remove();
    return context;
  }
}
