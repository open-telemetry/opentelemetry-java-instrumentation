/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.lettuce.v5_0;

import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;

import io.lettuce.core.RedisFuture;
import io.lettuce.core.protocol.AsyncCommand;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

/** Instruments the method that the sync API uses to wait for a command. */
class LettuceFuturesInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return namedOneOf(
        "io.lettuce.core.LettuceFutures",
        // since 6.0, LettuceFutures delegates to this class and the sync API calls it directly
        "io.lettuce.core.internal.Futures");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("awaitOrCancel").and(takesArgument(0, named("io.lettuce.core.RedisFuture"))),
        getClass().getName() + "$AwaitOrCancelAdvice");
  }

  @SuppressWarnings("unused")
  public static class AwaitOrCancelAdvice {

    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    @Nullable
    public static LettuceSyncWait onEnter(@Advice.Argument(0) RedisFuture<?> future) {
      return future instanceof AsyncCommand
          ? LettuceSyncWait.start((AsyncCommand<?, ?, ?>) future)
          : null;
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable LettuceSyncWait syncWait) {
      if (syncWait != null) {
        syncWait.end(throwable);
      }
    }
  }
}
