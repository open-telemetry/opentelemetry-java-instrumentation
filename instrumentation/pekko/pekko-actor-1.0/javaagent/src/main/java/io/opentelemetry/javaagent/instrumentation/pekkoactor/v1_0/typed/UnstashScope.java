/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.pekkoactor.v1_0.typed;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;
import javax.annotation.Nullable;

/**
 * Holds the scope of the stashed message that is currently being unstashed. A message is
 * interpreted right after it is taken from the stash, so its scope stays open until the next
 * message is taken from the stash or until unstashing ends.
 */
public final class UnstashScope {

  private static final ScopedThreadValue<UnstashScope> currentUnstashScope =
      new ScopedThreadValue<>();

  @Nullable private Scope scope;

  private UnstashScope() {}

  @Nullable
  static UnstashScope start() {
    return currentUnstashScope.set(new UnstashScope());
  }

  static void end(@Nullable UnstashScope previous) {
    UnstashScope unstashScope = currentUnstashScope();
    if (unstashScope != null) {
      unstashScope.close();
    }
    currentUnstashScope.restore(previous);
  }

  @Nullable
  static UnstashScope currentUnstashScope() {
    return currentUnstashScope.get();
  }

  void switchTo(@Nullable Context context) {
    close();
    // a message stashed without a context was sent in the root context, make root current so that
    // it doesn't run in the context of the message that triggered the unstash
    scope = (context != null ? context : Context.root()).makeCurrent();
  }

  private void close() {
    if (scope != null) {
      scope.close();
      scope = null;
    }
  }
}
