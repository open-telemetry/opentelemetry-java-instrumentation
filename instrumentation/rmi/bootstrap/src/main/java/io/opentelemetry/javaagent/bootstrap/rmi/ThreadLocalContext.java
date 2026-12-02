/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.rmi;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;
import java.util.function.Function;
import javax.annotation.Nullable;

public final class ThreadLocalContext {
  public static final ThreadLocalContext INSTANCE = new ThreadLocalContext();
  private final ThreadLocal<Function<Context, Context>> pendingContextExtractor;

  private ThreadLocalContext() {
    pendingContextExtractor = new ThreadLocal<>();
  }

  public void set(@Nullable Function<Context, Context> contextExtractor) {
    if (contextExtractor == null) {
      pendingContextExtractor.remove();
    } else {
      pendingContextExtractor.set(contextExtractor);
    }
  }

  @Nullable
  public Context getAndResetContext() {
    // The dispatcher hands the carrier to the next RMI or Spring RMI server invocation. Consume it
    // before extraction so a failed propagator cannot leave state for a later invocation.
    Function<Context, Context> contextExtractor = pendingContextExtractor.get();
    pendingContextExtractor.remove();
    if (contextExtractor == null) {
      return null;
    }
    Context context = contextExtractor.apply(Context.current());
    return Span.fromContext(context).getSpanContext().isValid() ? context : null;
  }
}
