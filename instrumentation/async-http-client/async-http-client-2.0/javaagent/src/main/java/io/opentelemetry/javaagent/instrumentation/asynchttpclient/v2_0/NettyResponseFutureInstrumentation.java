/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0;

import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.RESPONSE_FUTURE_REQUEST_CONTEXT;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.returns;
import static net.bytebuddy.matcher.ElementMatchers.takesNoArguments;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.internal.CompletableFutureBridge;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.Advice.AssignReturned;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.asynchttpclient.netty.NettyResponseFuture;

class NettyResponseFutureInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("org.asynchttpclient.netty.NettyResponseFuture");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("toCompletableFuture").and(takesNoArguments()).and(returns(CompletableFuture.class)),
        getClass().getName() + "$WrapFutureAdvice");
    transformer.applyAdviceToMethod(
        named("loadContent").or(named("getContent")).and(takesNoArguments()),
        getClass().getName() + "$LoadContentAdvice");
  }

  @SuppressWarnings("unused")
  public static class WrapFutureAdvice {

    @AssignReturned.ToReturned
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static CompletableFuture<?> onExit(@Advice.Return CompletableFuture<?> result) {
      return CompletableFutureBridge.wrap(result, Context.current());
    }
  }

  @SuppressWarnings("unused")
  public static class LoadContentAdvice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static RequestContext onEnter(@Advice.This NettyResponseFuture<?> future) {
      AsyncHandlerRequestState<RequestContext> state = RESPONSE_FUTURE_REQUEST_CONTEXT.get(future);
      return state == null ? null : state.get();
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.This NettyResponseFuture<?> future,
        @Advice.Enter @Nullable RequestContext originalRequestContext,
        @Advice.Thrown @Nullable Throwable throwable) {
      // AHC's shared completion future can throw before invoking its terminal handler.
      if (originalRequestContext == null) {
        return;
      }
      if (throwable instanceof CancellationException
          && !future.isCancelled()
          && originalRequestContext.clearFromHandlerState()) {
        originalRequestContext.clearFromResponseFutureState();
        originalRequestContext.endCancelledCompletion();
      } else if (!originalRequestContext.isCurrentInHandlerState()) {
        originalRequestContext.clearFromResponseFutureState();
      }
    }
  }
}
