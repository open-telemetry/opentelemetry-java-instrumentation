/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.rmi;

import io.opentelemetry.context.Context;
import java.util.function.UnaryOperator;
import javax.annotation.Nullable;

public final class ThreadLocalContext {
  public static final ThreadLocalContext INSTANCE = new ThreadLocalContext();
  // ContextDispatcher hands off the carrier to the next remote method, which consumes it once.
  // Rejected payloads clear the handoff with set(null).
  private final ThreadLocal<UnaryOperator<Context>> pendingContextExtractor;

  private ThreadLocalContext() {
    pendingContextExtractor = new ThreadLocal<>();
  }

  public void set(@Nullable UnaryOperator<Context> contextExtractor) {
    if (contextExtractor == null) {
      pendingContextExtractor.remove();
    } else {
      pendingContextExtractor.set(contextExtractor);
    }
  }

  @Nullable
  public UnaryOperator<Context> getAndResetContextExtractor() {
    UnaryOperator<Context> contextExtractor = pendingContextExtractor.get();
    pendingContextExtractor.remove();
    return contextExtractor;
  }
}
