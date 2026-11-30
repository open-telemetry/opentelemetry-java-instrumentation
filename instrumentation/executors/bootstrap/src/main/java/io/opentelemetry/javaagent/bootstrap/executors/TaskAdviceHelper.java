/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.executors;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import javax.annotation.Nullable;

/** Advice helper methods for concurrent task (e.g. {@link Runnable}) instrumentations. */
public final class TaskAdviceHelper {

  /**
   * Retrieve and clear the {@link PropagatedContext} associated with this {@code task}. Will return
   * {@code null} if there's no context attached to this {@code task}.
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
