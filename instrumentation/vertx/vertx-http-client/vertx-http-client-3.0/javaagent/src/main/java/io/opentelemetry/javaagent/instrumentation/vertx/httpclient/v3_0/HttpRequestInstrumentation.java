/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.httpclient.v3_0;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.implementsInterface;
import static io.opentelemetry.javaagent.instrumentation.vertx.httpclient.v3_0.VertxClientSingletons.CONTEXTS;
import static io.opentelemetry.javaagent.instrumentation.vertx.httpclient.v3_0.VertxClientSingletons.REQUEST_INFO;
import static io.opentelemetry.javaagent.instrumentation.vertx.httpclient.v3_0.VertxClientSingletons.instrumenter;
import static net.bytebuddy.matcher.ElementMatchers.isPrivate;
import static net.bytebuddy.matcher.ElementMatchers.nameStartsWith;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import io.opentelemetry.javaagent.instrumentation.vertx.httpclient.common.v3_0.Contexts;
import io.opentelemetry.javaagent.instrumentation.vertx.httpclient.common.v3_0.ExceptionHandlerWrapper;
import io.vertx.core.Handler;
import io.vertx.core.http.HttpClientRequest;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpMethod;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.Advice.AssignReturned;
import net.bytebuddy.asm.Advice.AssignReturned.ToArguments.ToArgument;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

/**
 * Two things happen in this instrumentation.
 *
 * <p>First, request advice starts spans and handles request failures and cancellation. Response
 * advice ends spans when the response body completes. As Vert.x is an async framework, calls to the
 * instrumented methods may happen from different threads. Thus, the context is stored in {@code
 * HttpClientRequest} itself.
 *
 * <p>Second, when HttpClientRequest calls any method that actually performs write on the underlying
 * Netty channel, {@link MountContextAdvice} scopes that method call into the context captured on
 * the first step. This ensures proper context transfer between the client who actually initiated
 * the http call and the Netty Channel that will perform that operation. The main result of this
 * transfer is a suppression of Netty CLIENT span.
 */
class HttpRequestInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<ClassLoader> classLoaderOptimization() {
    return hasClassesNamed("io.vertx.core.http.HttpClientRequest");
  }

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return implementsInterface(named("io.vertx.core.http.HttpClientRequest"));
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        nameStartsWith("end").or(named("sendHead")), getClass().getName() + "$EndRequestAdvice");

    transformer.applyAdviceToMethod(
        named("handleException").and(takesArgument(0, Throwable.class)),
        getClass().getName() + "$HandleExceptionAdvice");

    transformer.applyAdviceToMethod(
        named("reset").and(takesArgument(0, Throwable.class)),
        getClass().getName() + "$ResetAdvice");

    // handleResponse declares HttpClientResponseImpl in Vert.x 3.0
    // and HttpClientResponse in Vert.x 3.9.
    transformer.applyAdviceToMethod(
        named("handleResponse")
            .and(
                takesArgument(
                    0,
                    namedOneOf(
                        "io.vertx.core.http.HttpClientResponse",
                        "io.vertx.core.http.impl.HttpClientResponseImpl"))),
        getClass().getName() + "$HandleResponseAdvice");

    transformer.applyAdviceToMethod(
        isPrivate().and(nameStartsWith("write").or(nameStartsWith("connected"))),
        getClass().getName() + "$MountContextAdvice");

    transformer.applyAdviceToMethod(
        named("exceptionHandler").and(takesArgument(0, named("io.vertx.core.Handler"))),
        getClass().getName() + "$ExceptionHandlerAdvice");
  }

  @SuppressWarnings("unused")
  public static class EndRequestAdvice {

    public static class AdviceScope {
      private final Contexts contexts;
      private final Scope scope;

      private AdviceScope(Contexts contexts, Scope scope) {
        this.contexts = contexts;
        this.scope = scope;
      }

      @Nullable
      public static AdviceScope start(HttpClientRequest request) {
        VertxRequestInfo requestInfo = REQUEST_INFO.get(request);
        if (requestInfo == null) {
          return null;
        }

        // Skip if this request has already been instrumented.
        Contexts contexts = CONTEXTS.get(request);
        if (contexts != null) {
          return null;
        }

        Context parentContext = Context.current();
        if (!instrumenter().shouldStart(parentContext, request)) {
          return null;
        }
        Context context = instrumenter().start(parentContext, request);
        contexts = new Contexts(parentContext, context, instrumenter());
        CONTEXTS.set(request, contexts);
        return new AdviceScope(contexts, context.makeCurrent());
      }

      public void end(@Nullable Throwable throwable, HttpClientRequest request) {
        scope.close();
        if (throwable != null) {
          contexts.end(request, null, throwable);
        }
      }
    }

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope attachContext(@Advice.This HttpClientRequest request) {
      return AdviceScope.start(request);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void endScope(
        @Advice.This HttpClientRequest request,
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable AdviceScope adviceScope) {
      if (adviceScope != null) {
        adviceScope.end(throwable, request);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class HandleExceptionAdvice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Scope handleException(
        @Advice.This HttpClientRequest request, @Advice.Argument(0) Throwable t) {

      Contexts contexts = CONTEXTS.get(request);
      if (contexts == null) {
        return null;
      }
      contexts.end(request, null, t);

      // Scoping all potential callbacks etc to the parent context
      return contexts.parentContext.makeCurrent();
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void handleExceptionExit(@Advice.Enter @Nullable Scope scope) {
      if (scope != null) {
        scope.close();
      }
    }
  }

  @SuppressWarnings("unused")
  public static class ResetAdvice {
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.This HttpClientRequest request,
        @Advice.Argument(0) Throwable throwable,
        @Advice.Return boolean reset) {
      Contexts contexts = CONTEXTS.get(request);
      if (reset && contexts != null) {
        contexts.end(request, null, throwable);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class HandleResponseAdvice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Scope handleResponseEnter(
        @Advice.This HttpClientRequest request, @Advice.Argument(0) HttpClientResponse response) {

      Contexts contexts = CONTEXTS.get(request);
      if (contexts == null) {
        return null;
      }
      contexts.responseReceived(request, response, request.method() == HttpMethod.CONNECT);

      // Scoping all potential callbacks etc to the parent context
      return contexts.parentContext.makeCurrent();
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void handleResponseExit(@Advice.Enter @Nullable Scope scope) {
      if (scope != null) {
        scope.close();
      }
    }
  }

  @SuppressWarnings("unused")
  public static class MountContextAdvice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Scope mountContext(@Advice.This HttpClientRequest request) {
      Contexts contexts = CONTEXTS.get(request);
      if (contexts == null) {
        return null;
      }
      return contexts.context.makeCurrent();
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void unmountContext(@Advice.Enter @Nullable Scope scope) {
      if (scope != null) {
        scope.close();
      }
    }
  }

  @SuppressWarnings("unused")
  public static class ExceptionHandlerAdvice {

    @Nullable
    @AssignReturned.ToArguments(@ToArgument(0))
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Handler<Throwable> wrapExceptionHandler(
        @Advice.This HttpClientRequest request,
        @Advice.Argument(0) @Nullable Handler<Throwable> handler) {
      if (handler == null) {
        return null;
      }
      return ExceptionHandlerWrapper.wrap(request, CONTEXTS, handler);
    }
  }
}
