/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.executors.common;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.bootstrap.executors.PropagatedContext;
import javax.annotation.Nullable;

/** Advice helper methods for concurrent task instrumentations. */
public final class TaskAdviceHelper {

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
