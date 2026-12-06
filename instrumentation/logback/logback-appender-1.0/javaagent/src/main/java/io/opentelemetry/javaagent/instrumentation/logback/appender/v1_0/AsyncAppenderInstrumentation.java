/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.logback.appender.v1_0;

import static io.opentelemetry.javaagent.bootstrap.logback.LogbackMdcState.currentDispatch;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.takesArguments;
import static io.opentelemetry.javaagent.instrumentation.logback.appender.v1_0.LogbackSingletons.publishMdc;
import static net.bytebuddy.matcher.ElementMatchers.named;

import ch.qos.logback.classic.spi.ILoggingEvent;
import io.opentelemetry.javaagent.bootstrap.logback.LogbackMdcState.Dispatch;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

class AsyncAppenderInstrumentation implements TypeInstrumentation {
  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("ch.qos.logback.classic.AsyncAppender");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("preprocess").and(takesArguments(named("ch.qos.logback.classic.spi.ILoggingEvent"))),
        getClass().getName() + "$PreprocessAdvice");
  }

  @SuppressWarnings("unused")
  public static class PreprocessAdvice {
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(@Advice.Argument(0) ILoggingEvent event) throws Throwable {
      Dispatch dispatch = currentDispatch().get();
      if (dispatch != null) {
        publishMdc(event, dispatch);
      }
    }
  }
}
