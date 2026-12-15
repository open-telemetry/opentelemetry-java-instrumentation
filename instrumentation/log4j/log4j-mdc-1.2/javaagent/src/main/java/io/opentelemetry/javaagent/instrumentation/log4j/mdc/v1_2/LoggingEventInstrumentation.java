/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.log4j.mdc.v1_2;

import static java.util.Collections.unmodifiableMap;
import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.context.Context;
import io.opentelemetry.javaagent.bootstrap.internal.AgentCommonConfig;
import io.opentelemetry.javaagent.bootstrap.internal.ConfiguredResourceAttributesHolder;
import io.opentelemetry.javaagent.bootstrap.internal.LogPatternInjection;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.util.HashMap;
import java.util.Hashtable;
import java.util.Map;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.Advice.AssignReturned;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.apache.log4j.MDC;
import org.apache.log4j.spi.LoggingEvent;

class LoggingEventInstrumentation implements TypeInstrumentation {
  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("org.apache.log4j.spi.LoggingEvent");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        isPublic().and(named("getMDC")).and(takesArgument(0, String.class)),
        getClass().getName() + "$GetMdcAdvice");
    transformer.applyAdviceToMethod(
        isPublic().and(named("getProperties")).and(takesArguments(0)),
        getClass().getName() + "$GetPropertiesAdvice");
  }

  @SuppressWarnings("unused")
  public static class GetPropertiesAdvice {
    @AssignReturned.ToReturned
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static Map<String, Object> onExit(
        @Advice.This LoggingEvent event, @Advice.Return Map<String, Object> properties) {
      if (!LogPatternInjection.isEnabled()) {
        return properties;
      }
      Map<String, Object> result = new HashMap<>(properties);
      for (Map.Entry<String, String> entry :
          ConfiguredResourceAttributesHolder.getResourceAttributes().entrySet()) {
        String key = entry.getKey();
        // Match getMDC(): reserved correlation keys come from application MDC or the span,
        // never from resource attributes, including when no valid span is present.
        if (!key.equals(AgentCommonConfig.get().getTraceIdKey())
            && !key.equals(AgentCommonConfig.get().getSpanIdKey())
            && !key.equals(AgentCommonConfig.get().getTraceFlagsKey())) {
          result.putIfAbsent(key, entry.getValue());
        }
      }
      if (result.get(AgentCommonConfig.get().getTraceIdKey()) != null) {
        return unmodifiableMap(result);
      }
      Context context = VirtualFieldHelper.CONTEXT.get(event);
      if (context != null) {
        SpanContext span = Span.fromContext(context).getSpanContext();
        if (span.isValid()) {
          result.putIfAbsent(AgentCommonConfig.get().getTraceIdKey(), span.getTraceId());
          result.putIfAbsent(AgentCommonConfig.get().getSpanIdKey(), span.getSpanId());
          result.putIfAbsent(
              AgentCommonConfig.get().getTraceFlagsKey(), span.getTraceFlags().asHex());
        }
      }
      return unmodifiableMap(result);
    }
  }

  @SuppressWarnings("unused")
  public static class GetMdcAdvice {

    @AssignReturned.ToReturned
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static Object onExit(
        @Advice.This LoggingEvent event,
        @Advice.Argument(0) String key,
        @Advice.FieldValue("mdcCopy") @Nullable Hashtable<?, ?> mdcCopy,
        @Advice.Return @Nullable Object returnValue) {

      if (LogPatternInjection.isEnabled() && returnValue != null) {
        return returnValue;
      }

      String traceIdKey = AgentCommonConfig.get().getTraceIdKey();
      boolean traceId = traceIdKey.equals(key);
      boolean spanId = AgentCommonConfig.get().getSpanIdKey().equals(key);
      boolean traceFlags = AgentCommonConfig.get().getTraceFlagsKey().equals(key);

      if (!traceId && !spanId && !traceFlags) {
        // MDC resource attribute capture is opt-in, so this map is empty by default.
        if (ConfiguredResourceAttributesHolder.getResourceAttributes().isEmpty()) {
          return returnValue;
        }
        String resourceValue = ConfiguredResourceAttributesHolder.getAttributeValue(key);
        return resourceValue != null ? resourceValue : returnValue;
      }

      // Match LoggingEvent's original lookup without calling the instrumented getMDC again.
      Object originalTraceId;
      if (traceId) {
        originalTraceId = returnValue;
      } else {
        if (mdcCopy == null) {
          originalTraceId = null;
        } else {
          originalTraceId = mdcCopy.get(traceIdKey);
        }
        if (originalTraceId == null) {
          originalTraceId = MDC.get(traceIdKey);
        }
      }
      // Without a trace ID, the other correlation fields don't identify a trace.
      // Check only the trace ID to avoid extra lookups on the logging hot path.
      boolean hasExistingTraceCorrelation = originalTraceId != null;
      if (hasExistingTraceCorrelation) {
        return returnValue;
      }
      Context context = VirtualFieldHelper.CONTEXT.get(event);
      if (context == null) {
        return returnValue;
      }
      SpanContext spanContext = Span.fromContext(context).getSpanContext();
      if (!spanContext.isValid()) {
        return returnValue;
      }
      if (traceId) {
        return spanContext.getTraceId();
      }
      if (spanId) {
        return spanContext.getSpanId();
      }
      return spanContext.getTraceFlags().asHex();
    }
  }
}
