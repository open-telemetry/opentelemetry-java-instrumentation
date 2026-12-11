/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.httpclient.v5_0;

import static net.bytebuddy.matcher.ElementMatchers.isConstructor;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;

import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import io.opentelemetry.javaagent.instrumentation.vertx.httpclient.common.v3_0.Contexts;
import io.vertx.core.Handler;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpConnection;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.Advice.AssignReturned;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

class HttpClientResponseImplInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("io.vertx.core.http.impl.HttpClientResponseImpl");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(isConstructor(), getClass().getName() + "$ConstructorAdvice");
    transformer.applyAdviceToMethod(
        namedOneOf(
                "handler",
                "endHandler",
                "exceptionHandler",
                "customFrameHandler",
                "streamPriorityHandler")
            .and(takesArgument(0, named("io.vertx.core.Handler"))),
        getClass().getName() + "$HandlerAdvice");
    transformer.applyAdviceToMethod(named("handleEnd"), getClass().getName() + "$EndAdvice");
    transformer.applyAdviceToMethod(
        named("handleException").and(takesArgument(0, Throwable.class)),
        getClass().getName() + "$ExceptionAdvice");
    transformer.applyAdviceToMethod(
        namedOneOf("handleChunk", "handleUnknownFrame", "handlePriorityChange"),
        getClass().getName() + "$CallbackAdvice");
  }

  @SuppressWarnings("unused")
  public static class HandlerAdvice {
    @Nullable
    @AssignReturned.ToArguments(@AssignReturned.ToArguments.ToArgument(0))
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Handler<?> onEnter(
        @Advice.This HttpClientResponse response,
        @Advice.Argument(0) @Nullable Handler<?> handler) {
      Contexts contexts = VertxClientSingletons.CONTEXTS.get(response.request());
      return contexts == null ? handler : HandlerWrapper.wrap(handler, contexts.parentContext);
    }
  }

  @SuppressWarnings("unused")
  public static class ConstructorAdvice {
    @AssignReturned.ToReturned
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void setPeerAddress(
        @Advice.This HttpClientResponse response,
        @Advice.FieldValue("conn") HttpConnection connection) {
      VertxClientSingletons.setPeerAddress(
          response, connection == null ? null : connection.remoteAddress());
    }
  }

  @SuppressWarnings("unused")
  public static class EndAdvice {
    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Scope onEnter(@Advice.This HttpClientResponse response) {
      Contexts contexts = VertxClientSingletons.CONTEXTS.get(response.request());
      if (contexts == null) {
        return null;
      }
      if (response.statusCode() == 101 || response.statusCode() >= 200) {
        contexts.end(VertxClientSingletons.instrumenter(), response.request(), response, null);
      }
      return contexts.parentContext.makeCurrent();
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(@Advice.Enter @Nullable Scope scope) {
      if (scope != null) {
        scope.close();
      }
    }
  }

  @SuppressWarnings("unused")
  public static class ExceptionAdvice {
    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Scope onEnter(
        @Advice.This HttpClientResponse response, @Advice.Argument(0) Throwable throwable) {
      Contexts contexts = VertxClientSingletons.CONTEXTS.get(response.request());
      if (contexts == null) {
        return null;
      }
      contexts.end(VertxClientSingletons.instrumenter(), response.request(), response, throwable);
      return contexts.parentContext.makeCurrent();
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(@Advice.Enter @Nullable Scope scope) {
      if (scope != null) {
        scope.close();
      }
    }
  }

  @SuppressWarnings("unused")
  public static class CallbackAdvice {
    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Scope onEnter(@Advice.This HttpClientResponse response) {
      Contexts contexts = VertxClientSingletons.CONTEXTS.get(response.request());
      return contexts == null ? null : contexts.parentContext.makeCurrent();
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(@Advice.Enter @Nullable Scope scope) {
      if (scope != null) {
        scope.close();
      }
    }
  }
}
