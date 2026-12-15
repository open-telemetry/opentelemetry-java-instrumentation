/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.log4j.mdc.v1_2;

import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.context.Context;
import io.opentelemetry.javaagent.bootstrap.internal.AgentCommonConfig;
import io.opentelemetry.javaagent.bootstrap.internal.ConfiguredResourceAttributesHolder;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.util.Hashtable;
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
