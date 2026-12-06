/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.logback.appender.v1_0;

import static io.opentelemetry.javaagent.bootstrap.logback.LogbackMdcState.currentDispatch;
import static io.opentelemetry.javaagent.bootstrap.logback.LogbackMdcState.isCompatibleReturnType;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.implementsInterface;
import static io.opentelemetry.javaagent.instrumentation.logback.appender.v1_0.LogbackSingletons.EVENT_STATE;
import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import ch.qos.logback.classic.spi.ILoggingEvent;
import io.opentelemetry.instrumentation.logback.mdc.v1_0.internal.MdcContext;
import io.opentelemetry.javaagent.bootstrap.logback.LogbackMdcState.Dispatch;
import io.opentelemetry.javaagent.bootstrap.logback.LogbackMdcState.EventState;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.util.Map;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.Advice.AssignReturned;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.implementation.bytecode.assign.Assigner.Typing;
import net.bytebuddy.matcher.ElementMatcher;

class LoggingEventInstrumentation implements TypeInstrumentation {
  @Override
  public ElementMatcher<ClassLoader> classLoaderOptimization() {
    return hasClassesNamed("ch.qos.logback.classic.spi.ILoggingEvent");
  }

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return implementsInterface(named("ch.qos.logback.classic.spi.ILoggingEvent"));
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        isPublic().and(namedOneOf("getMDCPropertyMap", "getMdc")).and(takesArguments(0)),
        getClass().getName() + "$GetMdcAdvice");
  }

  @SuppressWarnings("unused")
  public static class GetMdcAdvice {
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    @Nullable
    public static Dispatch onEnter(@Advice.This ILoggingEvent event) {
      Dispatch dispatch = currentDispatch().get();
      if (dispatch == null || !dispatch.isFor(event)) {
        return null;
      }
      dispatch.enterCaptureGetter();
      return dispatch;
    }

    @AssignReturned.ToReturned
    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    @Nullable
    public static Map<String, String> onExit(
        @Advice.This ILoggingEvent event,
        @Advice.Origin("#r") String returnTypeName,
        @Advice.Enter @Nullable Dispatch dispatch,
        @Advice.Return(typing = Typing.DYNAMIC) @Nullable Map<String, String> mdc,
        @Advice.Thrown @Nullable Throwable throwable)
        throws Throwable {
      if (dispatch == null) {
        if (throwable == null) {
          EventState eventState = EVENT_STATE.get(event);
          if (eventState != null
              && isCompatibleReturnType(
                  returnTypeName, event.getClass().getClassLoader(), eventState.getMdc())) {
            return eventState.getMdc();
          }
        }
        return mdc;
      }
      boolean outermost = dispatch.exitCaptureGetter();
      if (throwable != null) {
        dispatch.fail();
        return mdc;
      }
      if (!outermost || dispatch.hasFailed()) {
        return mdc;
      }
      try {
        Map<String, String> stable = dispatch.getMdc();
        if (stable == null) {
          MdcContext tracked = new MdcContext(mdc);
          dispatch.setMdc(tracked, MdcContext.getApplicationMdc(tracked), tracked::putEnrichment);
          stable = tracked;
        }
        if (!isCompatibleReturnType(returnTypeName, event.getClass().getClassLoader(), stable)) {
          dispatch.fail();
          return mdc;
        }
        dispatch.markMdcInitialized();
        return stable;
      } catch (Throwable t) {
        dispatch.fail();
        throw t;
      }
    }
  }
}
