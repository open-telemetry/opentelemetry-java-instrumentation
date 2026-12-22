/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.rmi.v4_0.server;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.takesArguments;
import static io.opentelemetry.javaagent.instrumentation.spring.rmi.v4_0.SpringRmiSingletons.serverInstrumenter;
import static net.bytebuddy.matcher.ElementMatchers.named;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.bootstrap.rmi.RmiServerDispatch;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.rmi.Remote;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.springframework.remoting.rmi.RmiBasedExporter;
import org.springframework.remoting.support.RemoteInvocation;

public class ServerInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("org.springframework.remoting.rmi.RmiInvocationWrapper");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("invoke")
            .and(takesArguments(named("org.springframework.remoting.support.RemoteInvocation"))),
        getClass().getName() + "$InvokeMethodAdvice");
  }

  @SuppressWarnings("unused")
  public static class InvokeMethodAdvice {

    public static class AdviceScope {
      private final SpringRmiServerRequest request;
      private final Context context;
      private final Scope scope;

      private AdviceScope(SpringRmiServerRequest request, Context context, Scope scope) {
        this.request = request;
        this.context = context;
        this.scope = scope;
      }

      @Nullable
      public static AdviceScope start(
          Remote target, RmiBasedExporter rmiExporter, RemoteInvocation remoteInvocation) {
        RmiServerDispatch dispatch = RmiServerDispatch.take(target);
        if (dispatch == null) {
          return null;
        }

        Context parentContext = dispatch.extractParentContext(Context.current());
        if (parentContext == null) {
          return null;
        }
        SpringRmiServerRequest request =
            new SpringRmiServerRequest(
                rmiExporter.getServiceInterface(),
                remoteInvocation.getMethodName(),
                remoteInvocation.getParameterTypes());

        if (!serverInstrumenter().shouldStart(parentContext, request)) {
          return null;
        }

        Context context = serverInstrumenter().start(parentContext, request);
        return new AdviceScope(request, context, context.makeCurrent());
      }

      public void end(@Nullable Throwable throwable) {
        scope.close();
        serverInstrumenter().end(context, request, null, throwable);
      }
    }

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope onEnter(
        @Advice.This Remote target,
        @Advice.FieldValue("rmiExporter") RmiBasedExporter rmiExporter,
        @Advice.Argument(0) RemoteInvocation remoteInv) {
      return AdviceScope.start(target, rmiExporter, remoteInv);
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
