/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.logback.appender.v1_0;

import static io.opentelemetry.javaagent.bootstrap.logback.LogbackMdcState.currentDispatch;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.takesArguments;
import static io.opentelemetry.javaagent.instrumentation.logback.appender.v1_0.LogbackSingletons.CAPTURE_CODE_ATTRIBUTES;
import static io.opentelemetry.javaagent.instrumentation.logback.appender.v1_0.LogbackSingletons.CAPTURE_MDC_AFTER_APPENDERS;
import static io.opentelemetry.javaagent.instrumentation.logback.appender.v1_0.LogbackSingletons.mapper;
import static io.opentelemetry.javaagent.instrumentation.logback.appender.v1_0.LogbackSingletons.publishMdc;
import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.named;

import ch.qos.logback.classic.spi.ILoggingEvent;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.logs.LogRecordBuilder;
import io.opentelemetry.api.logs.LoggerProvider;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.bootstrap.CallDepth;
import io.opentelemetry.javaagent.bootstrap.logback.LogbackMdcState.Dispatch;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

class LogbackInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("ch.qos.logback.classic.Logger");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        isPublic()
            .and(named("callAppenders"))
            .and(takesArguments(named("ch.qos.logback.classic.spi.ILoggingEvent"))),
        getClass().getName() + "$CallAppendersAdvice");
  }

  @SuppressWarnings("unused")
  public static class CallAppendersAdvice {

    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Capture methodEnter(@Advice.Argument(0) ILoggingEvent event) throws Throwable {
      // need to track call depth across all loggers in order to avoid double capture when one
      // logging framework delegates to another
      CallDepth callDepth = CallDepth.forClass(LoggerProvider.class);
      Capture capture = new Capture(callDepth);
      if (callDepth.getAndIncrement() != 0) {
        return capture;
      }
      try {
        if (CAPTURE_MDC_AFTER_APPENDERS) {
          capture.dispatch = new Dispatch(event, Context.current());
          Dispatch dispatch = capture.dispatch;
          dispatch.setMdcPublisher(() -> publishMdc(event, dispatch));
          capture.previous = currentDispatch().set(capture.dispatch);
          // Logback lazily resolves these values from the stack/thread calling its getters.
          if (CAPTURE_CODE_ATTRIBUTES) {
            event.getCallerData();
          }
          event.getThreadName();
          if (event.getMDCPropertyMap() != capture.dispatch.getMdc()
              || capture.dispatch.getMdc() == null
              || capture.dispatch.hasFailed()) {
            capture.dispatch.fail();
          } else {
            capture.dispatch.markMdcInitialized();
          }
        } else {
          mapper()
              .emit(
                  GlobalOpenTelemetry.get().getLogsBridge(), event, Thread.currentThread().getId());
        }
      } catch (Throwable t) {
        if (capture.dispatch != null) {
          currentDispatch().restore(capture.previous);
        }
        callDepth.decrementAndGet();
        throw t;
      }
      return capture;
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void methodExit(
        @Advice.Argument(0) ILoggingEvent event,
        @Advice.Enter @Nullable Capture capture,
        @Advice.Thrown @Nullable Throwable throwable)
        throws Throwable {
      if (capture == null) {
        return;
      }
      try {
        Dispatch dispatch = capture.dispatch;
        if (dispatch != null) {
          publishMdc(event, dispatch);
          if (throwable == null && !dispatch.hasFailed()) {
            try (Scope ignored = dispatch.getContext().makeCurrent()) {
              LogRecordBuilder builder =
                  mapper()
                      .map(
                          GlobalOpenTelemetry.get().getLogsBridge(),
                          event,
                          Thread.currentThread().getId());
              if (!dispatch.hasFailed()) {
                publishMdc(event, dispatch);
                builder.emit();
              }
            }
          }
        }
      } finally {
        if (capture.dispatch != null) {
          currentDispatch().restore(capture.previous);
        }
        capture.callDepth.decrementAndGet();
      }
    }
  }

  public static final class Capture {
    private final CallDepth callDepth;
    @Nullable private Dispatch dispatch;
    @Nullable private Dispatch previous;

    private Capture(CallDepth callDepth) {
      this.callDepth = callDepth;
    }
  }
}
