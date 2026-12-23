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
import io.opentelemetry.instrumentation.api.config.IncludeExclude;
import io.opentelemetry.instrumentation.api.incubator.config.internal.DeclarativeConfigUtil;
import io.opentelemetry.instrumentation.api.incubator.config.internal.SelectorConfig;
import io.opentelemetry.javaagent.bootstrap.ExceptionLogger;
import io.opentelemetry.javaagent.bootstrap.internal.AgentCommonConfig;
import io.opentelemetry.javaagent.bootstrap.internal.ConfiguredResourceAttributesHolder;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.apache.logging.log4j.core.ContextDataInjector;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.impl.ThreadContextDataInjector.ForCopyOnWriteThreadContextMap;
import org.apache.logging.log4j.core.impl.ThreadContextDataInjector.ForDefaultThreadContextMap;
import org.apache.logging.log4j.core.impl.ThreadContextDataInjector.ForGarbageFreeThreadContextMap;
import org.apache.logging.log4j.util.SortedArrayStringMap;
import org.apache.logging.log4j.util.StringMap;

public final class ContextDataInjectorHelper {
  private static final IncludeExclude baggageSelector =
      SelectorConfig.resolveSelector(
          DeclarativeConfigUtil.getInstrumentationConfig(
              GlobalOpenTelemetry.get(), "log4j_context_data"),
          "log4j-context-data",
          "baggage",
          SelectorConfig.Stability.STABLE,
          false);
  private static final boolean BAGGAGE_ENABLED = !baggageSelector.isEmpty();
  private static final String TRACE_ID_KEY = AgentCommonConfig.get().getTraceIdKey();
  private static final String SPAN_ID_KEY = AgentCommonConfig.get().getSpanIdKey();
  private static final String TRACE_FLAGS_KEY = AgentCommonConfig.get().getTraceFlagsKey();
  private static final Map<String, String> resourceAttributes =
      ConfiguredResourceAttributesHolder.getResourceAttributes();

  public static StringMap injectCustomContextData(
      ContextDataInjector injector,
      @Nullable List<Property> properties,
      @Nullable StringMap reusable) {
    StringMap contextData = injector.injectContextData(properties, reusable);
    Class<?> type = injector.getClass();
    if (type == ForDefaultThreadContextMap.class
        || type == ForCopyOnWriteThreadContextMap.class
        || type == ForGarbageFreeThreadContextMap.class) {
      // The built-in injectors are enriched even when called from an application event factory.
      return contextData;
    }
    return enrich(contextData, true);
  }

  public static StringMap enrichStockResult(
      ContextDataInjector injector, @Nullable StringMap reusable, StringMap contextData) {
    // Only the built-in garbage-free injector's reusable map is owned by this log event.
    boolean copy =
        injector.getClass() != ForGarbageFreeThreadContextMap.class
            || contextData != reusable
            || contextData.isFrozen();
    return enrich(contextData, copy);
  }

  private static StringMap enrich(StringMap contextData, boolean copy) {
    try {
      return addContextData(contextData, copy);
    } catch (Throwable t) {
      ExceptionLogger.logSuppressedError("Error enriching Log4j context data", t);
      return contextData;
    }
  }

  private static StringMap addContextData(StringMap contextData, boolean copy) {
    StringMap enriched = contextData;
    Context context = Context.current();
    SpanContext spanContext = Span.fromContext(context).getSpanContext();
    if (spanContext.isValid() && !contextData.containsKey(TRACE_ID_KEY)) {
      enriched = put(contextData, enriched, copy, TRACE_ID_KEY, spanContext.getTraceId());
      enriched = put(contextData, enriched, copy, SPAN_ID_KEY, spanContext.getSpanId());
      enriched =
          put(contextData, enriched, copy, TRACE_FLAGS_KEY, spanContext.getTraceFlags().asHex());
    }
    Baggage baggage = BAGGAGE_ENABLED ? Baggage.fromContext(context) : Baggage.empty();
    if (!baggage.isEmpty()) {
      for (Map.Entry<String, BaggageEntry> entry : baggage.asMap().entrySet()) {
        String key = entry.getKey();
        if (baggageSelector.matches(key)) {
          enriched = put(contextData, enriched, copy, "baggage." + key, entry.getValue().getValue());
        }
      }
    }
    for (Map.Entry<String, String> entry : resourceAttributes.entrySet()) {
      enriched = put(contextData, enriched, copy, entry.getKey(), entry.getValue());
    }
    if (enriched != contextData && contextData.isFrozen()) {
      enriched.freeze();
    }
    return enriched;
  }

  private static StringMap put(
      StringMap original, StringMap enriched, boolean copy, String key, String value) {
    if (copy && enriched == original) {
      enriched = new SortedArrayStringMap(original);
    }
    enriched.putValue(key, value);
    return enriched;
  }

  private ContextDataInjectorHelper() {}
}
