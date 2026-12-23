/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.log4j.contextdata.v2_17;

import static java.util.Collections.emptyMap;
import static java.util.Collections.unmodifiableMap;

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
import io.opentelemetry.instrumentation.log4j.contextdata.v2_17.internal.ContextDataKeys;
import io.opentelemetry.javaagent.bootstrap.internal.ConfiguredResourceAttributesHolder;
import io.opentelemetry.javaagent.bootstrap.internal.LogPatternInjection;
import java.util.HashMap;
import java.util.Map;
import org.apache.logging.log4j.ThreadContext;
import org.apache.logging.log4j.core.util.ContextDataProvider;

/**
 * Implementation of Log4j 2's {@link ContextDataProvider} which is loaded via SPI. {@link
 * #supplyContextData()} is called when a log entry is created.
 */
public final class OpenTelemetryContextDataProvider implements ContextDataProvider {

  private static final boolean CONFIGURED_RESOURCE_ATTRIBUTE_ACCESSIBLE =
      isConfiguredResourceAttributeAccessible();
  private static final Map<String, String> staticContextData = getStaticContextData();

  private static Map<String, String> getStaticContextData() {
    if (CONFIGURED_RESOURCE_ATTRIBUTE_ACCESSIBLE) {
      return unmodifiableMap(ConfiguredResourceAttributesHolder.getResourceAttributes());
    }
    return emptyMap();
  }

  /**
   * Checks whether {@link ConfiguredResourceAttributesHolder} is available in classpath. The result
   * is true if {@link ConfiguredResourceAttributesHolder} can be loaded, false otherwise.
   *
   * @return A boolean
   */
  private static boolean isConfiguredResourceAttributeAccessible() {
    try {
      Class.forName(
          "io.opentelemetry.javaagent.bootstrap.internal.ConfiguredResourceAttributesHolder");
      return true;

    } catch (ClassNotFoundException ignored) {
      return false;
    }
  }

  /**
   * Returns context from the current span and baggage when available.
   *
   * @return A map containing string versions of the traceId, spanId, traceFlags and baggage
   *     entries, which can then be accessed from layout components
   */
  @Override
  public Map<String, String> supplyContextData() {
    Context context = Context.current();
    SpanContext spanContext = Span.fromContext(context).getSpanContext();
    Baggage baggage = Baggage.fromContext(context);
    // checking baggage.isEmpty() first to avoid initializing Configuration when possible
    boolean addBaggage = !baggage.isEmpty() && Configuration.BAGGAGE_ENABLED;
    // Without a trace ID, the other correlation fields don't identify a trace.
    // Check only the trace ID to avoid extra lookups on the logging hot path.
    boolean addTrace =
        spanContext.isValid()
            && !ThreadContext.containsKey(Configuration.contextDataKeys.getTraceIdKey());
    if (!addTrace && !addBaggage) {
      return staticContextData;
    }

    Map<String, String> contextData = new HashMap<>(staticContextData);
    if (addBaggage) {
      for (Map.Entry<String, BaggageEntry> entry : baggage.asMap().entrySet()) {
        String key = entry.getKey();
        if (Configuration.baggageSelector.matches(key)) {
          contextData.put("baggage." + key, entry.getValue().getValue());
        }
      }
    }

    if (addTrace) {
      ContextDataKeys contextDataKeys = Configuration.contextDataKeys;
      contextData.put(contextDataKeys.getTraceIdKey(), spanContext.getTraceId());
      // Let Log4j retain application correlation values, which may be non-strings.
      boolean preserveApplicationValues =
          CONFIGURED_RESOURCE_ATTRIBUTE_ACCESSIBLE && LogPatternInjection.isEnabled();
      if (!preserveApplicationValues
          || !ThreadContext.containsKey(contextDataKeys.getSpanIdKey())) {
        contextData.put(contextDataKeys.getSpanIdKey(), spanContext.getSpanId());
      }
      if (!preserveApplicationValues
          || !ThreadContext.containsKey(contextDataKeys.getTraceFlagsKey())) {
        contextData.put(contextDataKeys.getTraceFlagsKey(), spanContext.getTraceFlags().asHex());
      }
    }

    return contextData;
  }

  private static class Configuration {
    private static final IncludeExclude baggageSelector;
    private static final boolean BAGGAGE_ENABLED;

    static {
      DeclarativeConfigProperties config =
          DeclarativeConfigUtil.getInstrumentationConfig(
              GlobalOpenTelemetry.getOrNoop(), "log4j_context_data");
      // The Log4j ContextDataProvider SPI has no programmatic configuration surface, so fall
      // back to system properties and environment variables.
      baggageSelector =
          SelectorConfig.resolveSelector(
              config, "log4j-context-data", "baggage", SelectorConfig.Stability.STABLE, true);
      BAGGAGE_ENABLED = !baggageSelector.isEmpty();
    }

    private static final ContextDataKeys contextDataKeys =
        ContextDataKeys.create(GlobalOpenTelemetry.getOrNoop());
  }
}
