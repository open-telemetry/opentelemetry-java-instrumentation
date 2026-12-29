/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package jvmbootstraptest;

import static java.util.Collections.emptyMap;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.context.Scope;
import java.util.List;
import java.util.Map;
import org.apache.logging.log4j.CloseableThreadContext;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.ThreadContext;
import org.apache.logging.log4j.core.ContextDataInjector;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.impl.ContextDataInjectorFactory;
import org.apache.logging.log4j.core.util.ContextDataProvider;
import org.apache.logging.log4j.util.ReadOnlyStringMap;
import org.apache.logging.log4j.util.SortedArrayStringMap;
import org.apache.logging.log4j.util.StringMap;

public class Log4jStartupProbe {
  private static volatile boolean mainStarted;
  private static volatile Boolean providerDiscoveredBeforeMain;
  private static volatile boolean customInjectorUsed;

  public static void main(String[] args) {
    mainStarted = true;
    boolean earlyStartup = Boolean.parseBoolean(args[0]);
    boolean customInjector = Boolean.parseBoolean(args[1]);
    try {
      Logger logger = LogManager.getLogger(Log4jStartupProbe.class);
      logWithSpan(logger, "first", earlyStartup || customInjector, earlyStartup, customInjector);
      logWithSpan(logger, "second", false, earlyStartup, customInjector);
      logger.info("outside span");
      if (customInjector) {
        if (!customInjectorUsed) {
          throw new IllegalStateException("Expected the custom injector to supply event context");
        }
      } else if (!Boolean.valueOf(earlyStartup).equals(providerDiscoveredBeforeMain)) {
        throw new IllegalStateException(
            "Expected Log4j to discover providers "
                + (earlyStartup ? "before" : "after")
                + " entering main");
      }
    } finally {
      LogManager.shutdown();
    }
  }

  @SuppressWarnings("SystemOut") // The parent test captures the probe's output.
  private static void logWithSpan(
      Logger logger,
      String message,
      boolean withApplicationSpanId,
      boolean earlyStartup,
      boolean customInjector) {
    Span span = GlobalOpenTelemetry.getTracer("log4j-startup").spanBuilder(message).startSpan();
    try (Scope ignored = span.makeCurrent();
        CloseableThreadContext.Instance mdc =
            CloseableThreadContext.put("request", "application")) {
      SpanContext context = span.getSpanContext();
      if (!context.isValid()) {
        throw new IllegalStateException("Expected a valid span from the agent");
      }
      if (!customInjector) {
        StringMap contextData =
            ContextDataInjectorFactory.createInjector()
                .injectContextData(null, new SortedArrayStringMap());
        if (contextData.containsKey("trace_id") == earlyStartup) {
          throw new IllegalStateException(
              "The stock injector's SPI correlation did not match startup order");
        }
      }
      String spanId = customInjector ? "" : context.getSpanId();
      if (withApplicationSpanId) {
        spanId = "application-span-id";
        mdc.put("span_id", spanId);
      }
      System.out.printf(
          "EXPECTED|%s|%s|%s|%s|application%n",
          message,
          customInjector ? "" : context.getTraceId(),
          spanId,
          customInjector ? "" : context.getTraceFlags().asHex());
      logger.info(message);
    } finally {
      span.end();
    }
  }

  // Log4j initializes this test provider when it discovers and instantiates SPI providers.
  public static final class StartupMarker implements ContextDataProvider {
    static {
      providerDiscoveredBeforeMain = !mainStarted;
    }

    @Override
    public Map<String, String> supplyContextData() {
      return emptyMap();
    }
  }

  public static final class CustomInjector implements ContextDataInjector {
    @Override
    public StringMap injectContextData(List<Property> properties, StringMap reusable) {
      customInjectorUsed = true;
      return new SortedArrayStringMap(ThreadContext.getImmutableContext());
    }

    @Override
    @SuppressWarnings("deprecation") // Required by ContextDataInjector.
    public ReadOnlyStringMap rawContextData() {
      return new SortedArrayStringMap(ThreadContext.getImmutableContext());
    }
  }

  private Log4jStartupProbe() {}
}
