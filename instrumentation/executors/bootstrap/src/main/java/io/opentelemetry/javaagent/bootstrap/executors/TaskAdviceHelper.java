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
      VirtualField<T, PropagatedContext> forkJoinField,
      VirtualField<Runnable, PropagatedContext> runnableField,
      VirtualField<Callable<?>, PropagatedContext> callableField,
      T task) {
    Context context = getAndClearPropagatedContext(forkJoinField, task);
    if (task instanceof Runnable) {
      Context runnableContext = getAndClearPropagatedContext(runnableField, (Runnable) task);
      if (context == null) {
        context = runnableContext;
      }
    }
    if (task instanceof Callable) {
      Context callableContext = getAndClearPropagatedContext(callableField, (Callable<?>) task);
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

  private TaskAdviceHelper() {}
}
