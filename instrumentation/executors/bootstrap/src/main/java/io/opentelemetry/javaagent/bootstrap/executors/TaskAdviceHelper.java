/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.executors;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import java.util.concurrent.Callable;
import javax.annotation.Nullable;

/** Advice helper methods for concurrent task (e.g. {@link Runnable}) instrumentations. */
public final class TaskAdviceHelper {

  /**
   * Consume the contexts attached to a fork-join task, which may have been submitted as a runnable
   * or callable without wrapping. Clear every applicable association, but use the first available
   * context in fork-join task, runnable, callable order.
   */
  @Nullable
  public static <T> Context getAndClearForkJoinTaskContext(
      VirtualField<T, PropagatedContext> forkJoinField, T task) {
    Context context = getAndClearPropagatedContext(forkJoinField, task);
    if (task instanceof Runnable) {
      Context runnableContext =
          getAndClearPropagatedContext(ForkJoinFields.RUNNABLE_PROPAGATED_CONTEXT, (Runnable) task);
      if (context == null) {
        context = runnableContext;
      }
    }
    if (task instanceof Callable) {
      Context callableContext =
          getAndClearPropagatedContext(
              ForkJoinFields.CALLABLE_PROPAGATED_CONTEXT, (Callable<?>) task);
      if (context == null) {
        context = callableContext;
      }
    }
    return context;
  }

  /**
   * Remove the task's virtual-field association and return its captured context. Returns {@code
   * null} if no context is attached or if it has already been consumed.
   */
  @Nullable
  public static <T> Context getAndClearPropagatedContext(
      VirtualField<T, PropagatedContext> virtualField, T task) {
    PropagatedContext propagatedContext = virtualField.get(task);
    if (propagatedContext != null) {
      // setting the field to null removes it from the fallback map
      virtualField.set(task, null);
      return propagatedContext.getAndClear();
    }
    return null;
  }

  // Other callers of this helper do not necessarily register the fork-join mappings.
  private static final class ForkJoinFields {
    private static final VirtualField<Runnable, PropagatedContext> RUNNABLE_PROPAGATED_CONTEXT =
        VirtualField.find(Runnable.class, PropagatedContext.class);
    private static final VirtualField<Callable<?>, PropagatedContext> CALLABLE_PROPAGATED_CONTEXT =
        VirtualField.find(Callable.class, PropagatedContext.class);
  }

  private TaskAdviceHelper() {}
}
