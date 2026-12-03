/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jetty.v12_0;

import static io.opentelemetry.javaagent.instrumentation.jetty.v12_0.Jetty12Singletons.helper;
import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.bootstrap.http.HttpServerResponseCustomizerHolder;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import io.opentelemetry.javaagent.instrumentation.jetty.v12_0.Jetty12Helper.RequestCompletion;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.eclipse.jetty.server.Request;
import org.eclipse.jetty.server.Response;

class Jetty12ServerInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("org.eclipse.jetty.server.Server");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("handle")
            .and(takesArgument(0, named("org.eclipse.jetty.server.Request")))
            .and(takesArgument(1, named("org.eclipse.jetty.server.Response")))
            .and(takesArgument(2, named("org.eclipse.jetty.util.Callback")))
            .and(isPublic()),
        getClass().getName() + "$HandlerAdvice");
  }

  @SuppressWarnings("unused")
  public static class HandlerAdvice {

    public static class AdviceScope {
      private final RequestCompletion completion;
      private final Scope scope;

      private AdviceScope(RequestCompletion completion, Scope scope) {
        this.completion = completion;
        this.scope = scope;
      }

      @Nullable
      public static AdviceScope start(Request request, Response response) {
        Context parentContext = Context.current();
        if (!helper().shouldStart(parentContext, request)) {
          return null;
        }
        RequestCompletion completion = helper().start(parentContext, request, response);
        Context context = completion.context();
        Scope scope = context.makeCurrent();
        HttpServerResponseCustomizerHolder.getCustomizer()
            .customize(context, response, Jetty12ResponseMutator.INSTANCE);
        return new AdviceScope(completion, scope);
      }

      public void end(@Nullable Throwable throwable) {
        scope.close();
        if (throwable != null) {
          completion.end(throwable);
        }
      }
    }

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope onEnter(
        @Advice.Argument(0) Request request, @Advice.Argument(1) Response response) {
      return AdviceScope.start(request, response);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void stopSpan(
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable AdviceScope adviceScope) {
      if (adviceScope != null) {
        adviceScope.end(throwable);
      }
    }
  }
}
