/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.logback.mdc.v1_0;

import static io.opentelemetry.javaagent.bootstrap.logback.LogbackMdcState.suppressMdcEnrichment;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.implementsInterface;
import static io.opentelemetry.javaagent.instrumentation.logback.mdc.v1_0.LogbackSingletons.ADD_BAGGAGE;
import static io.opentelemetry.javaagent.instrumentation.logback.mdc.v1_0.LogbackSingletons.CONTEXT;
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
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.util.Map;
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
    @AssignReturned.ToReturned
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static Map<String, String> onExit(
        @Advice.This ILoggingEvent event,
        @Advice.Return(typing = Typing.DYNAMIC) Map<String, String> contextData) {

      if (suppressMdcEnrichment().get() == event) {
        return contextData == null ? emptyMap() : contextData;
      }

      // Without a trace ID, the other correlation fields don't identify a trace.
      // Check only the trace ID to avoid extra lookups on the logging hot path.
      boolean hasExistingTraceCorrelation =
          contextData != null && contextData.containsKey(AgentCommonConfig.get().getTraceIdKey());
      Map<String, String> resourceAttributes =
          ConfiguredResourceAttributesHolder.getResourceAttributes();

      Context context = CONTEXT.get(event);
      if (context == null) {
        return contextData;
      }

      Baggage baggage = ADD_BAGGAGE ? Baggage.fromContext(context) : Baggage.empty();
      if (hasExistingTraceCorrelation) {
        if (baggage.isEmpty() && resourceAttributes.isEmpty()) {
          return contextData;
        }
      }

      Map<String, String> enrichedContextData = new MdcContext(contextData);
      if (ADD_BAGGAGE) {
        baggage.forEach((key, value) ->
            putMissingEnrichment(enrichedContextData, "baggage." + key, value.getValue()));
      }
      resourceAttributes.forEach(
          (key, value) -> putMissingEnrichment(enrichedContextData, key, value));

      if (!hasExistingTraceCorrelation) {
        SpanContext spanContext = Span.fromContext(context).getSpanContext();
        if (spanContext.isValid()) {
          putMissingCorrelationField(enrichedContextData, TRACE_ID_KEY, spanContext.getTraceId());
          putMissingCorrelationField(enrichedContextData, SPAN_ID_KEY, spanContext.getSpanId());
          putMissingCorrelationField(
              enrichedContextData, TRACE_FLAGS_KEY, spanContext.getTraceFlags().asHex());
        }
      }
      return enrichedContextData;
    }

    private static void putMissingEnrichment(
        Map<String, String> contextData, String key, String value) {
      if (!isCorrelationKey(key) && !contextData.containsKey(key)) {
        contextData.put(key, value);
      }
    }

    private static boolean isCorrelationKey(String key) {
      return key.equals(TRACE_ID_KEY) || key.equals(SPAN_ID_KEY) || key.equals(TRACE_FLAGS_KEY);
    }

    private static void putMissingCorrelationField(
        Map<String, String> contextData, String key, String value) {
      if (!contextData.containsKey(key)) {
        contextData.put(key, value);
      }
    }
  }
}
