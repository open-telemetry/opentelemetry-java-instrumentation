/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.rmi.v4_0.server;

import static io.opentelemetry.javaagent.instrumentation.spring.rmi.v4_0.SpringRmiSingletons.serverInstrumenter;
import static java.util.Objects.requireNonNull;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.bootstrap.CallDepth;
import io.opentelemetry.javaagent.bootstrap.rmi.ThreadLocalContext;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.util.function.UnaryOperator;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.springframework.remoting.rmi.RmiBasedExporter;
import org.springframework.remoting.support.RemoteInvocation;

public class ServerInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("org.springframework.remoting.rmi.RmiBasedExporter");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("invoke")
            .and(takesArgument(0, named("org.springframework.remoting.support.RemoteInvocation"))),
        getClass().getName() + "$InvokeMethodAdvice");
  }

  @SuppressWarnings("unused")
  public static class InvokeMethodAdvice {

    public static class AdviceScope {
      private final CallDepth callDepth;
      @Nullable private final SpringRmiServerRequest request;
      @Nullable private final Context context;
      @Nullable private final Scope scope;

      private AdviceScope(
          CallDepth callDepth,
          @Nullable SpringRmiServerRequest request,
          @Nullable Context context,
          @Nullable Scope scope) {
        this.callDepth = callDepth;
        this.request = request;
        this.context = context;
        this.scope = scope;
      }

      public static AdviceScope start(
          CallDepth callDepth, RmiBasedExporter rmiExporter, RemoteInvocation remoteInvocation) {
        if (callDepth.getAndIncrement() > 0) {
          return new AdviceScope(callDepth, null, null, null);
        }

        UnaryOperator<Context> contextExtractor =
            ThreadLocalContext.INSTANCE.getAndResetContextExtractor();
        if (contextExtractor == null) {
          return new AdviceScope(callDepth, null, null, null);
        }
        Context parentContext = Context.current();

        SpringRmiServerRequest request =
            new SpringRmiServerRequest(
                rmiExporter.getServiceInterface(),
                remoteInvocation.getMethodName(),
                remoteInvocation.getParameterTypes());

        if (!serverInstrumenter().shouldStart(parentContext, request)) {
          return new AdviceScope(callDepth, request, null, null);
        }

        parentContext = contextExtractor.apply(parentContext);
        if (!Span.fromContext(parentContext).getSpanContext().isValid()) {
          return new AdviceScope(callDepth, request, null, null);
        }
        Context context = serverInstrumenter().start(parentContext, request);
        return new AdviceScope(callDepth, request, context, context.makeCurrent());
      }

      public void end(@Nullable Throwable throwable) {
        if (callDepth.decrementAndGet() > 0 || scope == null) {
          return;
        }
        scope.close();
        // scope non-null implies context and request are both non-null (see start method above)
        serverInstrumenter().end(requireNonNull(context), requireNonNull(request), null, throwable);
      }
    }

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope onEnter(
        @Advice.This RmiBasedExporter thisObject, @Advice.Argument(0) RemoteInvocation remoteInv) {
      return AdviceScope.start(CallDepth.forClass(RmiBasedExporter.class), thisObject, remoteInv);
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
