/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.reactornetty.v1_0;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.implementsInterface;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.returns;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import io.opentelemetry.javaagent.bootstrap.CallDepth;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.util.function.BiFunction;
import java.util.function.Function;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.Advice.AssignReturned;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.ByteBufFlux;
import reactor.netty.ByteBufMono;
import reactor.netty.Connection;
import reactor.netty.http.client.HttpClient;
import reactor.netty.http.client.HttpClientResponse;

class ResponseReceiverInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<ClassLoader> classLoaderOptimization() {
    return hasClassesNamed("reactor.netty.http.client.HttpClient$ResponseReceiver");
  }

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return implementsInterface(named("reactor.netty.http.client.HttpClient$ResponseReceiver"));
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("response").and(takesArguments(0)).and(returns(named("reactor.core.publisher.Mono"))),
        getClass().getName() + "$ResponseMonoAdvice");
    transformer.applyAdviceToMethod(
        named("response")
            .and(takesArguments(BiFunction.class))
            .and(returns(named("reactor.core.publisher.Flux"))),
        getClass().getName() + "$ResponseFluxAdvice");
    transformer.applyAdviceToMethod(
        named("responseConnection")
            .and(takesArguments(BiFunction.class))
            .and(returns(named("reactor.core.publisher.Flux"))),
        getClass().getName() + "$ResponseConnectionAdvice");
    transformer.applyAdviceToMethod(
        named("responseContent")
            .and(takesArguments(0))
            .and(returns(named("reactor.netty.ByteBufFlux"))),
        getClass().getName() + "$ResponseContentAdvice");
    transformer.applyAdviceToMethod(
        named("responseSingle")
            .and(takesArguments(BiFunction.class))
            .and(returns(named("reactor.core.publisher.Mono"))),
        getClass().getName() + "$ResponseSingleAdvice");
  }

  public static class AdviceScope {
    @Nullable private final HttpClient.ResponseReceiver<?> modifiedReceiver;
    private final CallDepth callDepth;

    /**
     * Dedicated advice scope subclass that make instrumentation skip original method body using
     * {@code skipOn = Runnable.class } which does not require to expose an extra type
     */
    public static class SkipMethodBodyAdviceScope extends AdviceScope implements Runnable {
      private SkipMethodBodyAdviceScope(
          CallDepth callDepth, HttpClient.ResponseReceiver<?> receiver) {
        super(callDepth, receiver);
      }

      @Override
      public void run() {
        // do nothing, only using Runnable as a marker interface to enable skipping without
        // exposing the actual type
      }
    }

    private AdviceScope(CallDepth callDepth, @Nullable HttpClient.ResponseReceiver<?> receiver) {
      this.modifiedReceiver = receiver;
      this.callDepth = callDepth;
    }

    public static AdviceScope start(CallDepth callDepth, HttpClient.ResponseReceiver<?> receiver) {
      int previousCallDepth = callDepth.getAndIncrement();
      try {
        if (previousCallDepth > 0) {
          // original method body executed for nested calls
          return new AdviceScope(callDepth, null);
        }
        // original method body will be skipped due to return type and 'skipOn' value
        return new SkipMethodBodyAdviceScope(
            callDepth, HttpResponseReceiverInstrumenter.instrument(receiver));
      } catch (Throwable t) {
        callDepth.decrementAndGet();
        throw t;
      }
    }

    // visible for testing
    @Nullable
    static <T> T end(
        @Nullable AdviceScope scope, Function<HttpClient.ResponseReceiver<?>, T> receiverFunction) {
      // @AssignReturned.ToReturned ignores null, leaving the original return value unchanged.
      if (scope == null) {
        return null;
      }
      try {
        // Only the advice that skipped the original method can replace the result.
        return scope.modifiedReceiver == null
            ? null
            : receiverFunction.apply(scope.modifiedReceiver);
      } finally {
        // The replacement reenters the instrumented method, so keep the depth until it finishes.
        scope.callDepth.decrementAndGet();
      }
    }
  }

  @SuppressWarnings("unused")
  public static class ResponseMonoAdvice {

    @Advice.OnMethodEnter(suppress = Throwable.class, skipOn = Runnable.class, inline = false)
    public static AdviceScope onEnter(@Advice.This HttpClient.ResponseReceiver<?> receiver) {
      return AdviceScope.start(CallDepth.forClass(HttpClient.ResponseReceiver.class), receiver);
    }

    @AssignReturned.ToReturned
    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    @Nullable
    public static Mono<HttpClientResponse> onExit(@Advice.Enter @Nullable AdviceScope adviceScope) {
      return AdviceScope.end(adviceScope, HttpClient.ResponseReceiver::response);
    }
  }

  @SuppressWarnings("unused")
  public static class ResponseFluxAdvice {

    @Advice.OnMethodEnter(suppress = Throwable.class, skipOn = Runnable.class, inline = false)
    public static AdviceScope onEnter(@Advice.This HttpClient.ResponseReceiver<?> receiver) {
      return AdviceScope.start(CallDepth.forClass(HttpClient.ResponseReceiver.class), receiver);
    }

    @AssignReturned.ToReturned
    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    @Nullable
    public static <T extends HttpClient.ResponseReceiver<?>> Flux<?> onExit(
        @Advice.Argument(0)
            BiFunction<? super HttpClientResponse, ? super ByteBufFlux, ? extends Publisher<T>>
                receiveFunction,
        @Advice.Enter @Nullable AdviceScope adviceScope) {
      return AdviceScope.end(adviceScope, receiver -> receiver.response(receiveFunction));
    }
  }

  @SuppressWarnings("unused")
  public static class ResponseConnectionAdvice {

    @Advice.OnMethodEnter(suppress = Throwable.class, skipOn = Runnable.class, inline = false)
    public static AdviceScope onEnter(@Advice.This HttpClient.ResponseReceiver<?> receiver) {
      return AdviceScope.start(CallDepth.forClass(HttpClient.ResponseReceiver.class), receiver);
    }

    @AssignReturned.ToReturned
    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    @Nullable
    public static <T extends HttpClient.ResponseReceiver<?>> Flux<?> onExit(
        @Advice.Argument(0)
            BiFunction<? super HttpClientResponse, ? super Connection, ? extends Publisher<T>>
                receiveFunction,
        @Advice.Enter @Nullable AdviceScope adviceScope) {
      return AdviceScope.end(adviceScope, receiver -> receiver.responseConnection(receiveFunction));
    }
  }

  @SuppressWarnings("unused")
  public static class ResponseContentAdvice {

    @Advice.OnMethodEnter(suppress = Throwable.class, skipOn = Runnable.class, inline = false)
    public static AdviceScope onEnter(@Advice.This HttpClient.ResponseReceiver<?> receiver) {
      return AdviceScope.start(CallDepth.forClass(HttpClient.ResponseReceiver.class), receiver);
    }

    @AssignReturned.ToReturned
    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    @Nullable
    public static ByteBufFlux onExit(@Advice.Enter @Nullable AdviceScope adviceScope) {
      return AdviceScope.end(adviceScope, HttpClient.ResponseReceiver::responseContent);
    }
  }

  @SuppressWarnings("unused")
  public static class ResponseSingleAdvice {

    @Advice.OnMethodEnter(suppress = Throwable.class, skipOn = Runnable.class, inline = false)
    public static AdviceScope onEnter(@Advice.This HttpClient.ResponseReceiver<?> receiver) {
      return AdviceScope.start(CallDepth.forClass(HttpClient.ResponseReceiver.class), receiver);
    }

    @AssignReturned.ToReturned
    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    @Nullable
    public static <T extends HttpClient.ResponseReceiver<?>> Mono<?> onExit(
        @Advice.Argument(0)
            BiFunction<? super HttpClientResponse, ? super ByteBufMono, ? extends Mono<T>>
                receiveFunction,
        @Advice.Enter @Nullable AdviceScope adviceScope) {
      return AdviceScope.end(adviceScope, receiver -> receiver.responseSingle(receiveFunction));
    }
  }
}
