/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.log4j.contextdata.v2_7;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.baggage.BaggageEntry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.incubator.config.internal.DeclarativeConfigUtil;
import io.opentelemetry.javaagent.bootstrap.internal.AgentCommonConfig;
import io.opentelemetry.javaagent.bootstrap.internal.ConfiguredResourceAttributesHolder;
import java.util.List;
import java.util.Map;
import org.apache.logging.log4j.core.ContextDataInjector;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.util.ReadOnlyStringMap;
import org.apache.logging.log4j.util.SortedArrayStringMap;
import org.apache.logging.log4j.util.StringMap;

public class SpanDecoratingContextDataInjector implements ContextDataInjector {
  private static final boolean BAGGAGE_ENABLED =
      DeclarativeConfigUtil.getInstrumentationConfig(
              GlobalOpenTelemetry.get(), "log4j_context_data")
          .getBoolean("add_baggage", false);
  private static final String TRACE_ID_KEY = AgentCommonConfig.get().getTraceIdKey();
  private static final String SPAN_ID_KEY = AgentCommonConfig.get().getSpanIdKey();
  private static final String TRACE_FLAGS_KEY = AgentCommonConfig.get().getTraceFlagsKey();

  private static final StringMap staticContextData = getStaticContextData();

  private final ContextDataInjector delegate;

  public SpanDecoratingContextDataInjector(ContextDataInjector delegate) {
    this.delegate = delegate;
  }

  @Override
  public StringMap injectContextData(List<Property> list, StringMap stringMap) {
    StringMap contextData = delegate.injectContextData(list, stringMap);

    // Without a trace ID, the other correlation fields don't identify a trace.
    // Check only the trace ID to avoid extra lookups on the logging hot path.
    boolean hasTraceId = contextData.containsKey(TRACE_ID_KEY);
    if (hasTraceId && !BAGGAGE_ENABLED) {
      return staticContextData.isEmpty() ? contextData : newContextData(contextData);
    }
    Context context = Context.current();
    SpanContext currentContext = Span.fromContext(context).getSpanContext();
    Baggage baggage = BAGGAGE_ENABLED ? Baggage.fromContext(context) : Baggage.empty();
    boolean addBaggage = !baggage.isEmpty();
    boolean addTrace = !hasTraceId && currentContext.isValid();
    if (!addTrace && !addBaggage) {
      return staticContextData.isEmpty() ? contextData : newContextData(contextData);
    }

    StringMap newContextData = newContextData(contextData);
    if (addTrace) {
      newContextData.putValue(TRACE_ID_KEY, currentContext.getTraceId());
      newContextData.putValue(SPAN_ID_KEY, currentContext.getSpanId());
      newContextData.putValue(TRACE_FLAGS_KEY, currentContext.getTraceFlags().asHex());
    }

    if (addBaggage) {
      for (Map.Entry<String, BaggageEntry> entry : baggage.asMap().entrySet()) {
        // prefix all baggage values to avoid clashes with existing context
        String key = "baggage." + entry.getKey();
        if (!isCorrelationKey(key)) {
          newContextData.putValue(key, entry.getValue().getValue());
        }
      }
    }

    return newContextData;
  }

  @Override
  public ReadOnlyStringMap rawContextData() {
    return delegate.rawContextData();
  }

  private static StringMap newContextData(StringMap contextData) {
    StringMap newContextData = new SortedArrayStringMap(contextData);
    newContextData.putAll(staticContextData);
    return newContextData;
  }

  private static StringMap getStaticContextData() {
    StringMap map = new SortedArrayStringMap();
    for (Map.Entry<String, String> entry :
        ConfiguredResourceAttributesHolder.getResourceAttributes().entrySet()) {
      if (!isCorrelationKey(entry.getKey())) {
        map.putValue(entry.getKey(), entry.getValue());
      }
    }
    return map;
  }

  private static boolean isCorrelationKey(String key) {
    return TRACE_ID_KEY.equals(key) || SPAN_ID_KEY.equals(key) || TRACE_FLAGS_KEY.equals(key);
  }
}
