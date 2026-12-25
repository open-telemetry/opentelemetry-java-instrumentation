/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.log4j.contextdata.v2_7;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.baggage.BaggageEntry;
import io.opentelemetry.api.config.DeclarativeConfigProperties;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.config.IncludeExclude;
import io.opentelemetry.instrumentation.api.incubator.config.internal.DeclarativeConfigUtil;
import io.opentelemetry.instrumentation.api.incubator.config.internal.SelectorConfig;
import io.opentelemetry.javaagent.bootstrap.internal.AgentCommonConfig;
import io.opentelemetry.javaagent.bootstrap.internal.ConfiguredResourceAttributesHolder;
import io.opentelemetry.javaagent.bootstrap.internal.LogPatternInjection;
import java.util.List;
import java.util.Map;
import org.apache.logging.log4j.core.ContextDataInjector;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.util.ReadOnlyStringMap;
import org.apache.logging.log4j.util.SortedArrayStringMap;
import org.apache.logging.log4j.util.StringMap;

public class SpanDecoratingContextDataInjector implements ContextDataInjector {
  private static final IncludeExclude baggageSelector;
  private static final boolean BAGGAGE_ENABLED;

  static {
    DeclarativeConfigProperties config =
        DeclarativeConfigUtil.getInstrumentationConfig(
            GlobalOpenTelemetry.get(), "log4j_context_data");
    baggageSelector =
        SelectorConfig.resolveSelector(
            config, "log4j-context-data", "baggage", SelectorConfig.Stability.STABLE, false);
    BAGGAGE_ENABLED = !baggageSelector.isEmpty();
  }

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

    Context context = Context.current();
    SpanContext currentContext = Span.fromContext(context).getSpanContext();
    // Without a trace ID, the other correlation fields don't identify a trace.
    // Check only the trace ID to avoid extra lookups on the logging hot path.
    boolean addTrace = currentContext.isValid() && !contextData.containsKey(TRACE_ID_KEY);
    Baggage baggage = BAGGAGE_ENABLED ? Baggage.fromContext(context) : Baggage.empty();
    boolean addBaggage = !baggage.isEmpty();
    if (!addTrace && !addBaggage) {
      return staticContextData.isEmpty() ? contextData : newContextData(contextData);
    }

    StringMap newContextData = newContextData(contextData);
    if (addBaggage) {
      for (Map.Entry<String, BaggageEntry> entry : baggage.asMap().entrySet()) {
        String key = entry.getKey();
        if (baggageSelector.matches(key)) {
          newContextData.putValue("baggage." + key, entry.getValue().getValue());
        }
      }
    }

    if (addTrace) {
      newContextData.putValue(TRACE_ID_KEY, currentContext.getTraceId());
      boolean preserveApplicationValues = LogPatternInjection.isEnabled();
      newContextData.putValue(
          SPAN_ID_KEY,
          preserveApplicationValues && contextData.containsKey(SPAN_ID_KEY)
              ? contextData.getValue(SPAN_ID_KEY)
              : currentContext.getSpanId());
      newContextData.putValue(
          TRACE_FLAGS_KEY,
          preserveApplicationValues && contextData.containsKey(TRACE_FLAGS_KEY)
              ? contextData.getValue(TRACE_FLAGS_KEY)
              : currentContext.getTraceFlags().asHex());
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
      map.putValue(entry.getKey(), entry.getValue());
    }
    return map;
  }
}
