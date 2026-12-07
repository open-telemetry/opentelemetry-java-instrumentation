/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.implementsInterface;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.not;
import static net.bytebuddy.matcher.ElementMatchers.returns;
import static net.bytebuddy.matcher.ElementMatchers.takesNoArguments;

import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.asynchttpclient.ListenableFuture;

class ListenableFutureInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return implementsInterface(named("org.asynchttpclient.ListenableFuture"))
        .and(not(named("org.asynchttpclient.netty.NettyResponseFuture")));
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("toCompletableFuture").and(takesNoArguments()).and(returns(CompletableFuture.class)),
        getClass().getName() + "$ToCompletableFutureAdvice");
  }

  @SuppressWarnings("unused")
  public static class ToCompletableFutureAdvice {

    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    @Nullable
    public static ListenableFutureConversion.FutureConversionState onEnter(
        @Advice.This ListenableFuture<?> future) {
      return ListenableFutureConversion.onEnter(future);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.This ListenableFuture<?> future,
        @Advice.Enter @Nullable ListenableFutureConversion.FutureConversionState state,
        @Advice.Return @Nullable CompletableFuture<?> result,
        @Advice.Thrown @Nullable Throwable throwable) {
      ListenableFutureConversion.onExit(future, state, result, throwable);
    }
  }
}
