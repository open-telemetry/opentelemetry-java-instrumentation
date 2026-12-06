/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.logback.appender.v1_0;

import static io.opentelemetry.javaagent.bootstrap.logback.LogbackMdcState.currentDispatch;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import io.opentelemetry.javaagent.bootstrap.logback.LogbackMdcState.Dispatch;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

class AsyncAppenderInstrumentation implements TypeInstrumentation {
  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("ch.qos.logback.core.AsyncAppenderBase");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("put").and(takesArguments(Object.class)), getClass().getName() + "$PutAdvice");
  }

  @SuppressWarnings("unused")
  public static class PutAdvice {
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static void onEnter(@Advice.This Object appender, @Advice.Argument(0) Object event)
        throws Throwable {
      Dispatch dispatch = currentDispatch().get();
      if (dispatch == null || !dispatch.isFor(event)) {
        return;
      }
      for (Class<?> type = appender.getClass(); type != null; type = type.getSuperclass()) {
        if (type.getName().equals("ch.qos.logback.classic.AsyncAppender")) {
          dispatch.publishMdc();
          return;
        }
      }
    }
  }
}
