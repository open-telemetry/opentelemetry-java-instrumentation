/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.log4j.contextdata.v2_17;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.baggage.BaggageEntry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.incubator.config.internal.DeclarativeConfigUtil;
import io.opentelemetry.javaagent.bootstrap.internal.AgentCommonConfig;
import io.opentelemetry.javaagent.bootstrap.internal.ConfiguredResourceAttributesHolder;
import java.util.Map;
import org.apache.logging.log4j.ThreadContext;
import org.apache.logging.log4j.util.SortedArrayStringMap;
import org.apache.logging.log4j.util.StringMap;

final class Log4j2Singletons {
  private static final boolean ADD_BAGGAGE =
      DeclarativeConfigUtil.getInstrumentationConfig(
              GlobalOpenTelemetry.get(), "log4j_context_data")
          .getBoolean("add_baggage", false);
  private static final String TRACE_ID_KEY = AgentCommonConfig.get().getTraceIdKey();
  private static final String SPAN_ID_KEY = AgentCommonConfig.get().getSpanIdKey();
  private static final String TRACE_FLAGS_KEY = AgentCommonConfig.get().getTraceFlagsKey();
  private static final Map<String, String> resourceAttributes =
      ConfiguredResourceAttributesHolder.getResourceAttributes();

  static StringMap addContextData(StringMap contextData, boolean copy) {
    StringMap enriched = contextData;
    // Assume already instrumented event if traceId is present in ThreadContext.
    if (!ThreadContext.containsKey(TRACE_ID_KEY)) {
      Context context = Context.current();
      SpanContext spanContext = Span.fromContext(context).getSpanContext();
      if (spanContext.isValid()) {
        enriched = putIfAbsent(contextData, enriched, copy, TRACE_ID_KEY, spanContext.getTraceId());
        enriched = putIfAbsent(contextData, enriched, copy, SPAN_ID_KEY, spanContext.getSpanId());
        enriched =
            putIfAbsent(
                contextData, enriched, copy, TRACE_FLAGS_KEY, spanContext.getTraceFlags().asHex());
      }
      Baggage baggage = ADD_BAGGAGE ? Baggage.fromContext(context) : Baggage.empty();
      if (!baggage.isEmpty()) {
        for (Map.Entry<String, BaggageEntry> entry : baggage.asMap().entrySet()) {
          enriched =
              putIfAbsent(
                  contextData,
                  enriched,
                  copy,
                  "baggage." + entry.getKey(),
                  entry.getValue().getValue());
        }
      }
    }
    for (Map.Entry<String, String> entry : resourceAttributes.entrySet()) {
      enriched = putIfAbsent(contextData, enriched, copy, entry.getKey(), entry.getValue());
    }
    if (enriched != contextData && contextData.isFrozen()) {
      enriched.freeze();
    }
    return enriched;
  }

  private static StringMap putIfAbsent(
      StringMap original, StringMap enriched, boolean copy, String key, String value) {
    if (enriched.containsKey(key)) {
      return enriched;
    }
    if (copy && enriched == original) {
      enriched = new SortedArrayStringMap(original);
    }
    enriched.putValue(key, value);
    return enriched;
  }

  private Log4j2Singletons() {}
}
