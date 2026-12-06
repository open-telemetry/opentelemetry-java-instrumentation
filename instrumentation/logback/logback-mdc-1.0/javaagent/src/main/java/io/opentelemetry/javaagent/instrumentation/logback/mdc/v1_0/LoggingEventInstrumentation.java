/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.logback.mdc.v1_0;

import static io.opentelemetry.javaagent.bootstrap.logback.LogbackMdcState.currentDispatch;
import static io.opentelemetry.javaagent.bootstrap.logback.LogbackMdcState.isCompatibleReturnType;
import static io.opentelemetry.javaagent.bootstrap.logback.LogbackMdcState.suppressMdcEnrichment;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.implementsInterface;
import static io.opentelemetry.javaagent.instrumentation.logback.mdc.v1_0.LogbackSingletons.ADD_BAGGAGE;
import static io.opentelemetry.javaagent.instrumentation.logback.mdc.v1_0.LogbackSingletons.CONTEXT;
import static io.opentelemetry.javaagent.instrumentation.logback.mdc.v1_0.LogbackSingletons.EVENT_STATE;
import static io.opentelemetry.javaagent.instrumentation.logback.mdc.v1_0.LogbackSingletons.SPAN_ID_KEY;
import static io.opentelemetry.javaagent.instrumentation.logback.mdc.v1_0.LogbackSingletons.TRACE_FLAGS_KEY;
import static io.opentelemetry.javaagent.instrumentation.logback.mdc.v1_0.LogbackSingletons.TRACE_ID_KEY;
import static java.util.Collections.emptyMap;
import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import ch.qos.logback.classic.spi.ILoggingEvent;
import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.logback.mdc.v1_0.internal.MdcContext;
import io.opentelemetry.javaagent.bootstrap.internal.AgentCommonConfig;
import io.opentelemetry.javaagent.bootstrap.internal.ConfiguredResourceAttributesHolder;
import io.opentelemetry.javaagent.bootstrap.logback.LogbackMdcState.Dispatch;
import io.opentelemetry.javaagent.bootstrap.logback.LogbackMdcState.EventState;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.util.HashMap;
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
      dispatch.enterEnrichmentGetter();
      return dispatch;
    }

    @AssignReturned.ToReturned
    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static Map<String, String> onExit(
        @Advice.This ILoggingEvent event,
        @Advice.Origin("#r") String returnTypeName,
        @Advice.Enter @Nullable Dispatch dispatch,
        @Advice.Return(typing = Typing.DYNAMIC) Map<String, String> contextData,
        @Advice.Thrown @Nullable Throwable throwable)
        throws Throwable {

      if (dispatch != null) {
        boolean outermost = dispatch.exitEnrichmentGetter();
        if (throwable != null
            || !outermost
            || (dispatch.hasFailed() && !dispatch.isMdcInitialized())) {
          return contextData;
        }
        try {
          Map<String, String> stable = dispatch.getMdc();
          if (stable == null) {
            MdcContext mdc = new MdcContext(contextData);
            // The appender and MDC modules isolate their helpers. Share ownership operations
            // through bootstrap state, not casts to either module's MdcContext class.
            dispatch.setMdc(mdc, MdcContext.getApplicationMdc(mdc), mdc::putEnrichment);
            stable = mdc;
          }
          if (!isCompatibleReturnType(returnTypeName, event.getClass().getClassLoader(), stable)) {
            dispatch.fail();
            return contextData;
          }
          if (!dispatch.hasFailed() && !dispatch.isEnriched()) {
            if (!stable.containsKey(AgentCommonConfig.get().getTraceIdKey())) {
              enrich(dispatch, dispatch.getContext());
            }
            dispatch.markEnriched();
          }
          return stable;
        } catch (Throwable t) {
          dispatch.fail();
          throw t;
        }
      }

      if (throwable == null) {
        EventState eventState = EVENT_STATE.get(event);
        if (eventState != null) {
          if (isCompatibleReturnType(
              returnTypeName, event.getClass().getClassLoader(), eventState.getMdc())) {
            return eventState.getMdc();
          }
          return contextData;
        }
      }

      if (throwable != null) {
        return contextData;
      }
      if (suppressMdcEnrichment().get() == event) {
        return contextData == null ? emptyMap() : contextData;
      }

      if (contextData != null && contextData.containsKey(AgentCommonConfig.get().getTraceIdKey())) {
        // Assume already instrumented event if traceId is present.
        return contextData;
      }

      Context context = CONTEXT.get(event);
      if (context == null) {
        return contextData;
      }

      Map<String, String> spanContextData = new HashMap<>();
      if (contextData != null) {
        spanContextData.putAll(contextData);
      }

      SpanContext spanContext = Span.fromContext(context).getSpanContext();

      if (spanContext.isValid()) {
        spanContextData.put(TRACE_ID_KEY, spanContext.getTraceId());
        spanContextData.put(SPAN_ID_KEY, spanContext.getSpanId());
        spanContextData.put(TRACE_FLAGS_KEY, spanContext.getTraceFlags().asHex());
      }
      spanContextData.putAll(ConfiguredResourceAttributesHolder.getResourceAttributes());

      if (ADD_BAGGAGE) {
        Baggage baggage = Baggage.fromContext(context);

        baggage.forEach((key, value) ->
            spanContextData.put(
                // prefix all baggage values to avoid clashes with existing context
                "baggage." + key, value.getValue()));
      }

      return spanContextData;
    }

    private static void enrich(Dispatch dispatch, Context context) {
      SpanContext spanContext = Span.fromContext(context).getSpanContext();
      if (spanContext.isValid()) {
        dispatch.putEnrichment(TRACE_ID_KEY, spanContext.getTraceId());
        dispatch.putEnrichment(SPAN_ID_KEY, spanContext.getSpanId());
        dispatch.putEnrichment(TRACE_FLAGS_KEY, spanContext.getTraceFlags().asHex());
      }
      ConfiguredResourceAttributesHolder.getResourceAttributes().forEach(dispatch::putEnrichment);
      if (ADD_BAGGAGE) {
        Baggage.fromContext(context)
            .forEach((key, value) -> dispatch.putEnrichment("baggage." + key, value.getValue()));
      }
    }
  }
}
