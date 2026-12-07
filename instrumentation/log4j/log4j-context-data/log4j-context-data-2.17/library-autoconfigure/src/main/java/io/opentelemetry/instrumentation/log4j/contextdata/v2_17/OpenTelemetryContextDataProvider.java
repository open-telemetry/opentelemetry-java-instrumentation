/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.log4j.contextdata.v2_17;

import static java.util.Collections.emptyMap;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.baggage.BaggageEntry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.incubator.config.internal.DeclarativeConfigUtil;
import io.opentelemetry.instrumentation.api.internal.SystemProperty;
import io.opentelemetry.instrumentation.log4j.contextdata.v2_17.internal.ContextDataKeys;
import io.opentelemetry.javaagent.bootstrap.internal.ConfiguredResourceAttributesHolder;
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
      return ConfiguredResourceAttributesHolder.getResourceAttributes();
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
    if (!spanContext.isValid() && !addBaggage) {
      return preserveApplicationValues(staticContextData);
    }

    ContextDataKeys contextDataKeys = Configuration.contextDataKeys;
    if (ThreadContext.containsKey(contextDataKeys.getTraceIdKey())) {
      // Assume already instrumented event if traceId is present.
      return preserveApplicationValues(staticContextData);
    }

    Map<String, String> contextData = new HashMap<>(staticContextData);
    if (!ThreadContext.isEmpty()) {
      contextData.keySet().removeIf(ThreadContext::containsKey);
    }
    if (spanContext.isValid()) {
      contextData.put(contextDataKeys.getTraceIdKey(), spanContext.getTraceId());
      contextData.put(contextDataKeys.getSpanIdKey(), spanContext.getSpanId());
      contextData.put(contextDataKeys.getTraceFlagsKey(), spanContext.getTraceFlags().asHex());
    }

    if (addBaggage) {
      for (Map.Entry<String, BaggageEntry> entry : baggage.asMap().entrySet()) {
        String key = "baggage." + entry.getKey();
        if (!ThreadContext.containsKey(key)) {
          contextData.put(key, entry.getValue().getValue());
        }
      }
    }

    return contextData;
  }

  private static Map<String, String> preserveApplicationValues(Map<String, String> data) {
    if (data.isEmpty() || ThreadContext.isEmpty()) {
      return data;
    }
    Map<String, String> result = data;
    for (String key : data.keySet()) {
      if (ThreadContext.containsKey(key)) {
        if (result == data) {
          result = new HashMap<>(data);
        }
        // Log4j retains the original context value, including non-string values.
        result.remove(key);
      }
    }
    return result;
  }

  private static class Configuration {
    private static final boolean BAGGAGE_ENABLED =
        DeclarativeConfigUtil.getInstrumentationConfig(
                GlobalOpenTelemetry.getOrNoop(), "log4j_context_data")
            .getBoolean(
                "add_baggage",
                // OpenTelemetryContextDataProvider is a log4j ContextDataProvider SPI with no
                // programmatic API, and declarative instrumentation configuration is not stable
                // yet, so a system-property fallback is still needed.
                SystemProperty.getBoolean(
                    "otel.instrumentation.log4j-context-data.add-baggage", false));

    private static final ContextDataKeys contextDataKeys =
        ContextDataKeys.create(GlobalOpenTelemetry.getOrNoop());
  }
}
