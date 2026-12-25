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
import static io.opentelemetry.javaagent.instrumentation.logback.mdc.v1_0.LogbackSingletons.RESOURCE_ATTRIBUTES;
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
import io.opentelemetry.javaagent.bootstrap.internal.LogPatternInjection;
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
        return contextData == null ? emptyMap() : MdcContext.getApplicationMdc(contextData);
      }

      Context context = CONTEXT.get(event);
      if (context == null && RESOURCE_ATTRIBUTES.isEmpty()) {
        return contextData;
      }

      // Without a trace ID, the other correlation fields don't identify a trace.
      // Check only the trace ID to avoid extra lookups on the logging hot path.
      boolean hasExistingTraceCorrelation =
          contextData != null && contextData.containsKey(TRACE_ID_KEY);

      Baggage baggage =
          ADD_BAGGAGE && context != null ? Baggage.fromContext(context) : Baggage.empty();
      if (hasExistingTraceCorrelation && baggage.isEmpty() && RESOURCE_ATTRIBUTES.isEmpty()) {
        return contextData;
      }

      Map<String, String> enrichedContextData = new MdcContext(contextData);
      enrichedContextData.putAll(RESOURCE_ATTRIBUTES);
      baggage.forEach((key, value) -> enrichedContextData.put("baggage." + key, value.getValue()));

      if (!hasExistingTraceCorrelation && context != null) {
        SpanContext spanContext = Span.fromContext(context).getSpanContext();
        if (spanContext.isValid()) {
          enrichedContextData.put(TRACE_ID_KEY, spanContext.getTraceId());
          Map<String, String> applicationValues =
              LogPatternInjection.isEnabled() && contextData != null ? contextData : emptyMap();
          enrichedContextData.put(
              SPAN_ID_KEY, applicationValues.getOrDefault(SPAN_ID_KEY, spanContext.getSpanId()));
          enrichedContextData.put(
              TRACE_FLAGS_KEY,
              applicationValues.getOrDefault(TRACE_FLAGS_KEY, spanContext.getTraceFlags().asHex()));
        }
      }
      return enrichedContextData;
    }
  }
}
