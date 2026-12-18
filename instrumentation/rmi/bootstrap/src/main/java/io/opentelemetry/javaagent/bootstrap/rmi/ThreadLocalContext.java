/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.rmi;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;
import javax.annotation.Nullable;

public final class ThreadLocalContext {
  public static final ThreadLocalContext INSTANCE = new ThreadLocalContext();
  private final ScopedThreadValue<Context> callParent = new ScopedThreadValue<>();

  private ThreadLocalContext() {}

  @Nullable
  public Context set(@Nullable Context context) {
    return callParent.set(context);
  }

  public void restore(@Nullable Context previous) {
    callParent.restore(previous);
  }

  @Nullable
  public Context getAndResetContext() {
    return callParent.set(null);
  }
}
