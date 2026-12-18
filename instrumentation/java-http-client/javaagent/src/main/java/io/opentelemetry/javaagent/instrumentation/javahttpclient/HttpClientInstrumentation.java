/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.javahttpclient;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.extendsClass;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static io.opentelemetry.javaagent.instrumentation.javahttpclient.JavaHttpClientSingletons.instrumenter;
import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.nameStartsWith;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.not;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.javahttpclient.internal.CompletableFutureWrapper;
import io.opentelemetry.instrumentation.javahttpclient.internal.ResponseConsumer;
import io.opentelemetry.javaagent.bootstrap.CallDepth;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.Advice.AssignReturned;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

class HttpClientInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<ClassLoader> classLoaderOptimization() {
    return hasClassesNamed("java.net.http.HttpClient");
  }

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return nameStartsWith("java.net.")
        .or(nameStartsWith("jdk.internal."))
        .and(not(named("jdk.internal.net.http.HttpClientFacade")))
        .and(extendsClass(named("java.net.http.HttpClient")));
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("send").and(isPublic()).and(takesArgument(0, named("java.net.http.HttpRequest"))),
        getClass().getName() + "$SendAdvice");

    transformer.applyAdviceToMethod(
        named("sendAsync")
            .and(isPublic())
            .and(takesArgument(0, named("java.net.http.HttpRequest"))),
        getClass().getName() + "$SendAsyncAdvice");
  }

  @SuppressWarnings("unused")
  public static class SendAdvice {

    public static class AdviceScope {
      @Nullable private final Context context;
      private final Scope scope;
      private final HttpRequest request;

      private AdviceScope(@Nullable Context context, Scope scope, HttpRequest request) {
        this.context = context;
        this.scope = scope;
        this.request = request;
      }

      @Nullable
      public static AdviceScope start(HttpRequest request) {
        Context parentContext = Context.current();
        if (!instrumenter().shouldStart(parentContext, request)) {
          return new AdviceScope(
              null,
              JavaHttpClientSingletons.suppressContextInjection(parentContext).makeCurrent(),
              request);
        }

        Context context = instrumenter().start(parentContext, request);
        return new AdviceScope(context, context.makeCurrent(), request);
      }

      public void end(@Nullable HttpResponse<?> response, @Nullable Throwable throwable) {
        scope.close();
        if (context != null) {
          instrumenter().end(context, request, response, throwable);
        }
      }
    }

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope methodEnter(@Advice.Argument(value = 0) HttpRequest httpRequest) {
      return AdviceScope.start(httpRequest);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void methodExit(
        @Advice.Return @Nullable HttpResponse<?> httpResponse,
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable AdviceScope scope) {

      if (scope != null) {
        scope.end(httpResponse, throwable);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class SendAsyncAdvice {

    public static class AsyncAdviceScope {
      private final CallDepth callDepth;
      private final Context parentContext;
      @Nullable private final Context context;
      private final Scope scope;
      private final HttpRequest request;

      private AsyncAdviceScope(
          CallDepth callDepth,
          Context parentContext,
          @Nullable Context context,
          Scope scope,
          HttpRequest request) {
        this.callDepth = callDepth;
        this.parentContext = parentContext;
        this.context = context;
        this.scope = scope;
        this.request = request;
      }

      @Nullable
      static AsyncAdviceScope start(@Nullable HttpRequest request) {
        if (request == null) {
          return null;
        }
        CallDepth callDepth = CallDepth.forClass(HttpClient.class);
        int depth = callDepth.getAndIncrement();
        if (depth > 0) {
          callDepth.decrementAndGet();
          return null;
        }
        try {
          Context parentContext = Context.current();
          if (!instrumenter().shouldStart(parentContext, request)) {
            return new AsyncAdviceScope(
                callDepth,
                parentContext,
                null,
                JavaHttpClientSingletons.suppressContextInjection(parentContext).makeCurrent(),
                request);
          }
          Context context = instrumenter().start(parentContext, request);
          return new AsyncAdviceScope(
              callDepth, parentContext, context, context.makeCurrent(), request);
        } catch (Throwable t) {
          callDepth.decrementAndGet();
          throw t;
        }
      }

      @Nullable
      CompletableFuture<HttpResponse<?>> end(
          @Nullable Throwable throwable, @Nullable CompletableFuture<HttpResponse<?>> future) {
        callDepth.decrementAndGet();
        scope.close();
        if (context == null) {
          return future;
        }
        if (throwable != null || future == null) {
          instrumenter().end(context, request, null, throwable);
          return future;
        }
        return CompletableFutureWrapper.wrap(future, parentContext)
            .whenComplete(new ResponseConsumer(instrumenter(), context, request));
      }
    }

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AsyncAdviceScope methodEnter(
        @Advice.Argument(0) @Nullable HttpRequest httpRequest) {
      return AsyncAdviceScope.start(httpRequest);
    }

    @Nullable
    @AssignReturned.ToReturned
    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static CompletableFuture<HttpResponse<?>> methodExit(
        @Advice.Return @Nullable CompletableFuture<HttpResponse<?>> future,
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable AsyncAdviceScope scope) {
      return scope == null ? future : scope.end(throwable, future);
    }
  }
}
