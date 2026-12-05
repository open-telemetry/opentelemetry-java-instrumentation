/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.zio.v2_0;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.bootstrap.FiberContextStorage.FiberState;
import io.opentelemetry.javaagent.bootstrap.FiberContextStorage.FiberState.Activation;
import javax.annotation.Nullable;
import zio.Fiber;

final class FiberContext {
  private static final VirtualField<Fiber.Runtime<?, ?>, FiberState> RUNTIME_FIBER_CONTEXT =
      VirtualField.find(Fiber.Runtime.class, FiberState.class);

  static void capture(Fiber.Runtime<?, ?> fiber) {
    RUNTIME_FIBER_CONTEXT.set(fiber, new FiberState(Context.current()));
  }

  static void markCompleted(Fiber.Runtime<?, ?> fiber) {
    FiberState state = RUNTIME_FIBER_CONTEXT.get(fiber);
    if (state != null) {
      state.markCompleted();
    }
  }

  static final class EvaluationScope {
    private final FiberState state;
    private final Activation activation;

    @Nullable
    static EvaluationScope start(Fiber.Runtime<?, ?> fiber) {
      FiberState state = RUNTIME_FIBER_CONTEXT.get(fiber);
      return state == null ? null : new EvaluationScope(state);
    }

    private EvaluationScope(FiberState state) {
      this.state = state;
      activation = state.activate();
    }

    void end(Fiber.Runtime<?, ?> fiber) {
      FiberState.restore(activation);
      if (state.isCompleted()) {
        RUNTIME_FIBER_CONTEXT.set(fiber, null);
        state.discardScopes();
      }
    }
  }

  private FiberContext() {}
}
