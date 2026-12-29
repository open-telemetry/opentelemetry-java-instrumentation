/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package jvmbootstraptest;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.context.Scope;
import org.apache.logging.log4j.CloseableThreadContext;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class Log4jStartupProbe {
  public static void main(String[] args) {
    Logger logger = LogManager.getLogger(Log4jStartupProbe.class);
    logWithSpan(logger, "first", "application-span-id");
    logWithSpan(logger, "second", null);
    logger.info("outside span");
    LogManager.shutdown();
  }

  @SuppressWarnings("SystemOut") // The parent test captures the probe's output.
  private static void logWithSpan(Logger logger, String message, String applicationSpanId) {
    Span span = GlobalOpenTelemetry.getTracer("log4j-startup").spanBuilder(message).startSpan();
    try (Scope ignored = span.makeCurrent();
        CloseableThreadContext.Instance mdc =
            CloseableThreadContext.put("request", "application")) {
      SpanContext context = span.getSpanContext();
      if (!context.isValid()) {
        throw new IllegalStateException("Expected a valid span from the agent");
      }
      if (applicationSpanId != null) {
        mdc.put("span_id", applicationSpanId);
      }
      System.out.printf(
          "EXPECTED|%s|%s|%s|%s|application%n",
          message,
          context.getTraceId(),
          applicationSpanId == null ? context.getSpanId() : applicationSpanId,
          context.getTraceFlags().asHex());
      logger.info(message);
    } finally {
      span.end();
    }
  }

  private Log4jStartupProbe() {}
}
