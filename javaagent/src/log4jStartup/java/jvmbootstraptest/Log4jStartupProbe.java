/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package jvmbootstraptest;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.context.Scope;
import java.util.List;
import org.apache.logging.log4j.CloseableThreadContext;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.ThreadContext;
import org.apache.logging.log4j.core.ContextDataInjector;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.spi.ReadOnlyThreadContextMap;
import org.apache.logging.log4j.util.ReadOnlyStringMap;
import org.apache.logging.log4j.util.SortedArrayStringMap;
import org.apache.logging.log4j.util.StringMap;

public class Log4jStartupProbe {
  private static volatile boolean mainStarted;

  public static void main(String[] args) {
    mainStarted = true;
    Logger logger = LogManager.getLogger(Log4jStartupProbe.class);
    ReadOnlyThreadContextMap map = ThreadContext.getThreadContextMap();
    String mapClass = map == null ? "default" : map.getClass().getSimpleName();
    if (!mapClass.equals(args[0])) {
      throw new IllegalStateException(
          "Expected thread context map " + args[0] + ", got " + mapClass);
    }
    logSpan("first span", true);
    logSpan("second span", false);
    logger.info("outside span");
    LogManager.shutdown();
  }

  @SuppressWarnings("SystemOut") // The parent test captures the probe's output.
  private static void logSpan(String name, boolean withApplicationSpanId) {
    Logger logger = LogManager.getLogger(Log4jStartupProbe.class);
    Span span = GlobalOpenTelemetry.getTracer("log4j-startup-test").spanBuilder(name).startSpan();
    try {
      SpanContext context = span.getSpanContext();
      if (!context.isValid()) {
        throw new IllegalStateException("The probe did not get a valid span from the agent");
      }
      System.out.printf(
          "SPAN|%s|%s|%s%n",
          context.getTraceId(), context.getSpanId(), context.getTraceFlags().asHex());
      try (Scope ignored = span.makeCurrent();
          CloseableThreadContext.Instance threadContext =
              CloseableThreadContext.put("request", "application-value")) {
        logger.info(name);
        if (withApplicationSpanId) {
          try (CloseableThreadContext.Instance spanId =
              CloseableThreadContext.put("span_id", "application-span-id")) {
            logger.info("inside span with application span ID");
          }
        }
      }
    } finally {
      span.end();
    }
  }

  private Log4jStartupProbe() {}

  public static class InheritedContextDataInjector extends ContextDataInjectorBase
      implements ContextDataInjector {}

  public static class ContextDataInjectorBase {
    private final boolean createdBeforeMain = !mainStarted;

    public StringMap injectContextData(List<Property> properties, StringMap reusable) {
      StringMap contextData = new SortedArrayStringMap();
      ThreadContext.getImmutableContext().forEach(contextData::putValue);
      contextData.putValue("injector.created.before.main", Boolean.toString(createdBeforeMain));
      return contextData;
    }

    public ReadOnlyStringMap rawContextData() {
      StringMap contextData = new SortedArrayStringMap();
      ThreadContext.getImmutableContext().forEach(contextData::putValue);
      return contextData;
    }
  }
}
