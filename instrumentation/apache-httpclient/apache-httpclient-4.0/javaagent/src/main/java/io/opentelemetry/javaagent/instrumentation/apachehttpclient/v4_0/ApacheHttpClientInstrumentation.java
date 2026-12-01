/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.apachehttpclient.v4_0;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.implementsInterface;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.takesArguments;
import static io.opentelemetry.javaagent.instrumentation.apachehttpclient.v4_0.ApacheHttpClientSingletons.instrumenter;
import static net.bytebuddy.matcher.ElementMatchers.isAbstract;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.not;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.Advice.AssignReturned;
import net.bytebuddy.asm.Advice.AssignReturned.ToArguments.ToArgument;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.apache.http.HttpHost;
import org.apache.http.HttpRequest;
import org.apache.http.HttpResponse;
import org.apache.http.client.ResponseHandler;
import org.apache.http.client.methods.HttpUriRequest;

class ApacheHttpClientInstrumentation implements TypeInstrumentation {
  @Override
  public ElementMatcher<ClassLoader> classLoaderOptimization() {
    return hasClassesNamed("org.apache.http.client.HttpClient");
  }

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return implementsInterface(named("org.apache.http.client.HttpClient"));
  }

  @Override
  public void transform(TypeTransformer transformer) {
    // There are 8 execute(...) methods.  Depending on the version, they may or may not delegate
    // to each other. Thus, all methods need to be instrumented.  Because of argument position and
    // type, some methods can share the same advice class. Span suppression ensures only one span
    // is created.

    transformer.applyAdviceToMethod(
        named("execute")
            .and(not(isAbstract()))
            .and(takesArguments(named("org.apache.http.client.methods.HttpUriRequest"))),
        getClass().getName() + "$UriRequestAdvice");

    transformer.applyAdviceToMethod(
        named("execute")
            .and(not(isAbstract()))
            .and(
                takesArguments(
                    named("org.apache.http.client.methods.HttpUriRequest"),
                    named("org.apache.http.protocol.HttpContext"))),
        getClass().getName() + "$UriRequestAdvice");

    transformer.applyAdviceToMethod(
        named("execute")
            .and(not(isAbstract()))
            .and(
                takesArguments(
                    named("org.apache.http.client.methods.HttpUriRequest"),
                    named("org.apache.http.client.ResponseHandler"))),
        getClass().getName() + "$UriRequestWithHandlerAdvice");

    transformer.applyAdviceToMethod(
        named("execute")
            .and(not(isAbstract()))
            .and(
                takesArguments(
                    named("org.apache.http.client.methods.HttpUriRequest"),
                    named("org.apache.http.client.ResponseHandler"),
                    named("org.apache.http.protocol.HttpContext"))),
        getClass().getName() + "$UriRequestWithHandlerAdvice");

    transformer.applyAdviceToMethod(
        named("execute")
            .and(not(isAbstract()))
            .and(
                takesArguments(
                    named("org.apache.http.HttpHost"), named("org.apache.http.HttpRequest"))),
        getClass().getName() + "$RequestAdvice");

    transformer.applyAdviceToMethod(
        named("execute")
            .and(not(isAbstract()))
            .and(
                takesArguments(
                    named("org.apache.http.HttpHost"),
                    named("org.apache.http.HttpRequest"),
                    named("org.apache.http.protocol.HttpContext"))),
        getClass().getName() + "$RequestAdvice");

    transformer.applyAdviceToMethod(
        named("execute")
            .and(not(isAbstract()))
            .and(
                takesArguments(
                    named("org.apache.http.HttpHost"),
                    named("org.apache.http.HttpRequest"),
                    named("org.apache.http.client.ResponseHandler"))),
        getClass().getName() + "$RequestWithHandlerAdvice");

    transformer.applyAdviceToMethod(
        named("execute")
            .and(not(isAbstract()))
            .and(
                takesArguments(
                    named("org.apache.http.HttpHost"),
                    named("org.apache.http.HttpRequest"),
                    named("org.apache.http.client.ResponseHandler"),
                    named("org.apache.http.protocol.HttpContext"))),
        getClass().getName() + "$RequestWithHandlerAdvice");
  }

  public static class AdviceScope {
    private final ApacheHttpClientRequest otelRequest;
    private final Context context;
    @Nullable private final ResponseHandler<?> handler;
    private final Scope scope;

    private AdviceScope(
        ApacheHttpClientRequest otelRequest,
        Context parentContext,
        Context context,
        @Nullable ResponseHandler<?> handler) {
      this.otelRequest = otelRequest;
      this.context = context;
      this.handler =
          handler == null
              ? null
              : new WrappingStatusSettingResponseHandler<>(
                  context, parentContext, otelRequest, handler);
      this.scope = context.makeCurrent();
    }

    @Nullable
    public static AdviceScope start(
        ApacheHttpClientRequest otelRequest, @Nullable ResponseHandler<?> handler) {
      Context parentContext = Context.current();
      if (!instrumenter().shouldStart(parentContext, otelRequest)) {
        return null;
      }
      Context context = instrumenter().start(parentContext, otelRequest);
      return new AdviceScope(otelRequest, parentContext, context, handler);
    }

    public void end(@Nullable Object result, @Nullable Throwable throwable) {
      scope.close();
      if (throwable != null) {
        instrumenter().end(context, otelRequest, null, throwable);
      } else if (result instanceof HttpResponse) {
        instrumenter().end(context, otelRequest, (HttpResponse) result, null);
      }
      // ended in WrappingStatusSettingResponseHandler
    }
  }

  @SuppressWarnings("unused")
  public static class UriRequestAdvice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope methodEnter(@Advice.Argument(0) HttpUriRequest request) {
      return AdviceScope.start(new ApacheHttpClientRequest(request), null);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void methodExit(
        @Advice.Return @Nullable Object result,
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable AdviceScope adviceScope) {

      if (adviceScope != null) {
        adviceScope.end(result, throwable);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class UriRequestWithHandlerAdvice {

    @AssignReturned.ToArguments(@ToArgument(value = 1, index = 1))
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Object[] methodEnter(
        @Advice.Argument(0) HttpUriRequest request,
        @Advice.Argument(1) ResponseHandler<?> handler) {

      AdviceScope adviceScope = AdviceScope.start(new ApacheHttpClientRequest(request), handler);
      // Wrap the handler so we capture the status code
      return new Object[] {adviceScope, adviceScope == null ? handler : adviceScope.handler};
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void methodExit(
        @Advice.Return @Nullable Object result,
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter Object[] enterResult) {

      AdviceScope adviceScope = (AdviceScope) enterResult[0];
      if (adviceScope != null) {
        adviceScope.end(result, throwable);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class RequestAdvice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope methodEnter(
        @Advice.Argument(0) @Nullable HttpHost host, @Advice.Argument(1) HttpRequest request) {
      return AdviceScope.start(new ApacheHttpClientRequest(host, request), null);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void methodExit(
        @Advice.Return @Nullable Object result,
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable AdviceScope adviceScope) {

      if (adviceScope != null) {
        adviceScope.end(result, throwable);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class RequestWithHandlerAdvice {

    @AssignReturned.ToArguments(@ToArgument(value = 2, index = 1))
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Object[] methodEnter(
        @Advice.Argument(0) @Nullable HttpHost host,
        @Advice.Argument(1) HttpRequest request,
        @Advice.Argument(2) ResponseHandler<?> handler) {

      AdviceScope adviceScope =
          AdviceScope.start(new ApacheHttpClientRequest(host, request), handler);
      return new Object[] {
        adviceScope,
        // Wrap the handler so we capture the status code
        adviceScope == null ? handler : adviceScope.handler
      };
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void methodExit(
        @Advice.Return @Nullable Object result,
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter Object[] enterResult) {

      AdviceScope adviceScope = (AdviceScope) enterResult[0];
      if (adviceScope != null) {
        adviceScope.end(result, throwable);
      }
    }
  }
}
