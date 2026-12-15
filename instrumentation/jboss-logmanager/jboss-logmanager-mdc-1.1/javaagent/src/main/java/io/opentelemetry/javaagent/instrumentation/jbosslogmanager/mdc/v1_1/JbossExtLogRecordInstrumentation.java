/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jbosslogmanager.mdc.v1_1;

import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.javaagent.bootstrap.CallDepth;
import io.opentelemetry.javaagent.bootstrap.internal.AgentCommonConfig;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.util.Map;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.Advice.AssignReturned;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.jboss.logmanager.ExtLogRecord;

class JbossExtLogRecordInstrumentation implements TypeInstrumentation {
  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("org.jboss.logmanager.ExtLogRecord");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    // available since jboss-logmanager 1.1
    transformer.applyAdviceToMethod(
        isPublic().and(named("getMdc")).and(takesArgument(0, String.class)),
        getClass().getName() + "$GetMdcAdvice");

    // available since jboss-logmanager 1.3
    transformer.applyAdviceToMethod(
        isPublic().and(takesArguments(0)).and(named("getMdcCopy")),
        getClass().getName() + "$GetMdcCopyAdvice");
  }

  @SuppressWarnings("unused")
  public static class GetMdcAdvice {

    @Nullable
    @AssignReturned.ToReturned
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static String onExit(
        @Advice.This ExtLogRecord record,
        @Advice.Argument(0) String key,
        @Advice.Return @Nullable String value,
        @Advice.FieldValue(value = "mdcCopy", readOnly = true, optional = true) @Nullable
            Map<String, String> mdcCopy) {

      boolean traceId = AgentCommonConfig.get().getTraceIdKey().equals(key);
      boolean spanId = AgentCommonConfig.get().getSpanIdKey().equals(key);
      boolean traceFlags = AgentCommonConfig.get().getTraceFlagsKey().equals(key);

      if (!traceId && !spanId && !traceFlags) {
        return value;
      }
      SpanContext spanContext = JbossLogManagerHelper.getSpanContext(record);
      if (!spanContext.isValid()) {
        return value;
      }

      CallDepth callDepth = CallDepth.forClass(JbossLogManagerHelper.class);
      if (callDepth.getAndIncrement() > 0) {
        callDepth.decrementAndGet();
        return value;
      }
      try {
        // Without a trace ID, the other correlation fields don't identify a trace.
        // Check only the trace ID to avoid extra lookups on the logging hot path.
        // The nested getMdc call must return the original value, not an instrumented trace ID.
        String traceIdKey = AgentCommonConfig.get().getTraceIdKey();
        boolean hasExistingTraceCorrelation;
        if (mdcCopy != null) {
          hasExistingTraceCorrelation = mdcCopy.containsKey(traceIdKey);
        } else {
          hasExistingTraceCorrelation = traceId ? value != null : record.getMdc(traceIdKey) != null;
        }
        if (hasExistingTraceCorrelation) {
          return value;
        }
        if (traceId) {
          return spanContext.getTraceId();
        }
        if (spanId) {
          return spanContext.getSpanId();
        }
        return spanContext.getTraceFlags().asHex();
      } finally {
        callDepth.decrementAndGet();
      }
    }
  }

  @SuppressWarnings("unused")
  public static class GetMdcCopyAdvice {

    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.This ExtLogRecord record, @Advice.Return Map<String, String> value) {

      String traceIdKey = AgentCommonConfig.get().getTraceIdKey();
      boolean hasExistingTraceCorrelation = value.containsKey(traceIdKey);
      if (hasExistingTraceCorrelation) {
        return;
      }

      SpanContext spanContext = JbossLogManagerHelper.getSpanContext(record);
      if (!spanContext.isValid()) {
        return;
      }

      value.put(AgentCommonConfig.get().getTraceIdKey(), spanContext.getTraceId());
      value.put(AgentCommonConfig.get().getSpanIdKey(), spanContext.getSpanId());
      value.put(AgentCommonConfig.get().getTraceFlagsKey(), spanContext.getTraceFlags().asHex());
    }
  }
}
