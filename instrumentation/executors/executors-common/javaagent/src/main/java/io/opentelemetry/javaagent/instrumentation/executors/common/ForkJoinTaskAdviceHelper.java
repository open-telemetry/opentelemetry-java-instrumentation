/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.executors.common;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.bootstrap.executors.PropagatedContext;
import io.opentelemetry.javaagent.bootstrap.executors.TaskAdviceHelper;
import java.util.concurrent.Callable;
import javax.annotation.Nullable;

/** Advice helper methods for fork-join task instrumentations. */
public final class ForkJoinTaskAdviceHelper {

  private static final VirtualField<Runnable, PropagatedContext> RUNNABLE_PROPAGATED_CONTEXT =
      VirtualField.find(Runnable.class, PropagatedContext.class);
  private static final VirtualField<Callable<?>, PropagatedContext> CALLABLE_PROPAGATED_CONTEXT =
      VirtualField.find(Callable.class, PropagatedContext.class);

  /**
   * Consume the contexts attached to a fork-join task, which may have been submitted as a runnable
   * or callable without wrapping. Clear every applicable association, but use the first available
   * context in fork-join task, runnable, callable order.
   */
  @Nullable
  public static <T> Context getAndClearForkJoinTaskContext(
      VirtualField<T, PropagatedContext> forkJoinField, T task) {
    Context context = TaskAdviceHelper.getAndClearPropagatedContext(forkJoinField, task);
    if (task instanceof Runnable) {
      Context runnableContext =
          TaskAdviceHelper.getAndClearPropagatedContext(
              RUNNABLE_PROPAGATED_CONTEXT, (Runnable) task);
      if (context == null) {
        context = runnableContext;
      }
    }
    if (task instanceof Callable) {
      Context callableContext =
          TaskAdviceHelper.getAndClearPropagatedContext(
              CALLABLE_PROPAGATED_CONTEXT, (Callable<?>) task);
      if (context == null) {
        context = callableContext;
      }
    }
    return context;
  }

  private ForkJoinTaskAdviceHelper() {}
}
