/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.zio.v2_0;

import static net.bytebuddy.matcher.ElementMatchers.isPrivate;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.returns;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;

import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import io.opentelemetry.javaagent.instrumentation.zio.v2_0.FiberContext.EvaluationScope;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import zio.Fiber;

class ZioFiberRuntimeInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("zio.internal.FiberRuntime");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    // The argument list differs across ZIO releases, but this method owns the full evaluation,
    // including the resume and suspend callbacks.
    transformer.applyAdviceToMethod(
        named("evaluateEffect").and(isPrivate()).and(returns(named("zio.Exit"))),
        getClass().getName() + "$EvaluateEffectAdvice");
    // Publishing the exit is terminal; onEnd can run while ZIO still has work to do.
    transformer.applyAdviceToMethod(
        named("setExitValue").and(isPrivate()).and(takesArgument(0, named("zio.Exit"))),
        getClass().getName() + "$SetExitValueAdvice");
  }

  @SuppressWarnings("unused")
  public static class EvaluateEffectAdvice {

    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    @Nullable
    public static EvaluationScope onEnter(@Advice.This Fiber.Runtime<?, ?> fiber) {
      return EvaluationScope.start(fiber);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.This Fiber.Runtime<?, ?> fiber, @Advice.Enter @Nullable EvaluationScope scope) {
      if (scope != null) {
        scope.end(fiber);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class SetExitValueAdvice {

    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static void onEnter(@Advice.This Fiber.Runtime<?, ?> fiber) {
      FiberContext.markCompleted(fiber);
    }
  }
}
