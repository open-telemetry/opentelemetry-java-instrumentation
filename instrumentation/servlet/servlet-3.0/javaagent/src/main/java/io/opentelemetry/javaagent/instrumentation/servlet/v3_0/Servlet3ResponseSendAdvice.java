/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v3_0;

import static io.opentelemetry.javaagent.instrumentation.servlet.v3_0.Servlet3Singletons.responseInstrumenter;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.incubator.semconv.util.ClassAndMethod;
import io.opentelemetry.javaagent.bootstrap.CallDepth;
import io.opentelemetry.javaagent.instrumentation.servlet.common.response.HttpServletResponseAdviceHelper;
import javax.annotation.Nullable;
import javax.servlet.http.HttpServletResponse;
import net.bytebuddy.asm.Advice;

public class Servlet3ResponseSendAdvice {

  public static class AdviceScope {
    private final CallDepth callDepth;
    @Nullable private final ClassAndMethod classAndMethod;
    @Nullable private final Context context;
    @Nullable private final Scope scope;

    public AdviceScope(CallDepth callDepth, Class<?> declaringClass, String methodName) {
      this.callDepth = callDepth;
      if (callDepth.getAndIncrement() > 0) {
        this.classAndMethod = null;
        this.context = null;
        this.scope = null;
        return;
      }
      HttpServletResponseAdviceHelper.StartResult result =
          HttpServletResponseAdviceHelper.startSpan(
              responseInstrumenter(), declaringClass, methodName);
      if (result != null) {
        classAndMethod = result.getClassAndMethod();
        context = result.getContext();
        scope = result.getScope();
      } else {
        classAndMethod = null;
        context = null;
        scope = null;
      }
    }

    public void exit(@Nullable Throwable throwable) {
      if (callDepth.decrementAndGet() > 0) {
        return;
      }
      HttpServletResponseAdviceHelper.stopSpan(
          responseInstrumenter(), throwable, context, scope, classAndMethod);
    }
  }

  @SuppressWarnings("unused")
  public static class MethodAdvice {

    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope start(
        @Advice.Origin("#t") Class<?> declaringClass, @Advice.Origin("#m") String methodName) {
      return new AdviceScope(
          CallDepth.forClass(HttpServletResponse.class), declaringClass, methodName);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void stopSpan(
        @Advice.Thrown @Nullable Throwable throwable, @Advice.Enter AdviceScope adviceScope) {
      adviceScope.exit(throwable);
    }
  }
}
