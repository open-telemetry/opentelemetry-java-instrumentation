/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.zio.v2_0;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import javax.annotation.Nullable;
import zio.Fiber;

class FiberContext {
  private static final VirtualField<Fiber.Runtime<?, ?>, FiberContext> RUNTIME_FIBER_CONTEXT =
      VirtualField.find(Fiber.Runtime.class, FiberContext.class);

  private Context context;

  private FiberContext(Context context) {
    this.context = context;
  }

  static void capture(Fiber.Runtime<?, ?> fiber) {
    RUNTIME_FIBER_CONTEXT.set(fiber, new FiberContext(Context.current()));
  }

  static class EvaluationScope {
    private final FiberContext fiberContext;
    private final Context previousContext;
    private final Scope scope;

    @Nullable
    static EvaluationScope start(Fiber.Runtime<?, ?> fiber) {
      FiberContext fiberContext = RUNTIME_FIBER_CONTEXT.get(fiber);
      return fiberContext == null ? null : new EvaluationScope(fiberContext);
    }

    private EvaluationScope(FiberContext fiberContext) {
      this.fiberContext = fiberContext;
      previousContext = Context.current();
      scope = fiberContext.context.makeCurrent();
    }

    void end() {
      fiberContext.context = Context.current();
      scope.close();

      // If user code left a scope open across suspension, closing our scope may not restore
      // the previous context. See https://github.com/open-telemetry/opentelemetry-java/issues/5303.
      if (Context.current() != previousContext) {
        previousContext.makeCurrent();
      }
    }
  }
}
