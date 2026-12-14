/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.logback.mdc.v1_0;

import ch.qos.logback.classic.spi.ILoggingEvent;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.incubator.config.internal.DeclarativeConfigUtil;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.bootstrap.internal.AgentCommonConfig;
import io.opentelemetry.javaagent.bootstrap.internal.ConfiguredResourceAttributesHolder;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

public class LogbackSingletons {
  public static final boolean ADD_BAGGAGE =
      DeclarativeConfigUtil.getInstrumentationConfig(GlobalOpenTelemetry.get(), "logback_mdc")
          .getBoolean("add_baggage", false);
  public static final String TRACE_ID_KEY = AgentCommonConfig.get().getTraceIdKey();
  public static final String SPAN_ID_KEY = AgentCommonConfig.get().getSpanIdKey();
  public static final String TRACE_FLAGS_KEY = AgentCommonConfig.get().getTraceFlagsKey();
  public static final Map<String, String> RESOURCE_ATTRIBUTES = getResourceAttributes();

  public static final VirtualField<ILoggingEvent, Context> CONTEXT =
      VirtualField.find(ILoggingEvent.class, Context.class);

  private static Map<String, String> getResourceAttributes() {
    Map<String, String> resourceAttributes = new HashMap<>();
    ConfiguredResourceAttributesHolder.getResourceAttributes()
        .forEach((key, value) -> {
          if (!isCorrelationKey(key)) {
            resourceAttributes.put(key, value);
          }
        });
    return Collections.unmodifiableMap(resourceAttributes);
  }

  private static boolean isCorrelationKey(String key) {
    return key.equals(TRACE_ID_KEY) || key.equals(SPAN_ID_KEY) || key.equals(TRACE_FLAGS_KEY);
  }

  private LogbackSingletons() {}
}
