/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.implementsInterface;
import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.COMPLETION_OWNER;
import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.LISTENABLE_FUTURE_REQUEST_STATE;
import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.associateResponseFuture;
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
import org.asynchttpclient.netty.NettyResponseFuture;

class ListenableFutureInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<ClassLoader> classLoaderOptimization() {
    return hasClassesNamed("org.asynchttpclient.ListenableFuture");
  }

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

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.This ListenableFuture<?> future,
        @Advice.Return @Nullable CompletableFuture<?> result,
        @Advice.Thrown @Nullable Throwable throwable) {
      if (throwable != null || result == null) {
        return;
      }
      AsyncHandlerRequestState<RequestContext> state = LISTENABLE_FUTURE_REQUEST_STATE.get(future);
      AsyncHttpClientSingletons.NativeFutureReference owner = COMPLETION_OWNER.get(result);
      NettyResponseFuture<?> nativeFuture = owner == null ? null : owner.get();
      if (state != null && nativeFuture != null) {
        associateResponseFuture(nativeFuture, state);
        LISTENABLE_FUTURE_REQUEST_STATE.set(future, null);
      }
    }
  }
}
