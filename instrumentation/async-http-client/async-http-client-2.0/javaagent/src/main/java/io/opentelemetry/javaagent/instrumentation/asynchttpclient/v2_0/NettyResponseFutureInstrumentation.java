/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0;

import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.COMPLETION_OWNER;
import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.RESPONSE_FUTURE_REQUEST_CONTEXT;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.returns;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;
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
    transformer.applyAdviceToMethod(
        named("cancel")
            .and(takesArgument(0, boolean.class))
            .or(named("abort").and(takesArgument(0, Throwable.class))),
        getClass().getName() + "$NativeTerminationAdvice");
  }

  @SuppressWarnings("unused")
  public static class WrapFutureAdvice {

    @AssignReturned.ToReturned
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static CompletableFuture<?> onExit(
        @Advice.This NettyResponseFuture<?> future, @Advice.Return CompletableFuture<?> result) {
      CompletableFuture<?> wrapped = CompletableFutureBridge.wrap(result, Context.current());
      COMPLETION_OWNER.set(wrapped, new AsyncHttpClientSingletons.NativeFutureReference(future));
      return wrapped;
    }
  }

  @SuppressWarnings("unused")
  public static class NativeTerminationAdvice {
    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(@Advice.This NettyResponseFuture<?> future) {
      if (future.isDone()) {
        AsyncHttpClientSingletons.ResponseFutureState state =
            RESPONSE_FUTURE_REQUEST_CONTEXT.get(future);
        if (state != null) {
          state.finish();
        }
      }
    }
  }

  @SuppressWarnings("unused")
  public static class LoadContentAdvice {

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.This NettyResponseFuture<?> future, @Advice.Thrown @Nullable Throwable throwable) {
      // AHC's shared completion future can throw before invoking its terminal handler.
      AsyncHttpClientSingletons.ResponseFutureState futureState =
          RESPONSE_FUTURE_REQUEST_CONTEXT.get(future);
      AsyncHandlerRequestState<RequestContext> state =
          futureState == null ? null : futureState.finish();
      if (state != null && throwable instanceof CancellationException && !future.isCancelled()) {
        RequestContext requestContext = state.take();
        if (requestContext != null) {
          requestContext.endCancelledCompletion();
        }
      }
    }
  }
}
