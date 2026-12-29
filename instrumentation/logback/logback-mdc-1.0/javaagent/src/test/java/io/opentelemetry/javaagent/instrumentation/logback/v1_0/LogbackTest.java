/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.logback.v1_0;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.LoggingEvent;
import io.opentelemetry.instrumentation.logback.mdc.v1_0.AbstractLogbackTest;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.slf4j.MDC;

class LogbackTest extends AbstractLogbackTest {

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Override
  public InstrumentationExtension getInstrumentationExtension() {
    return testing;
  }

  @Test
  void resourceAttributes() {
    logger.info("log message 1");

    List<ILoggingEvent> events = listAppender.list;

    assertThat(events).hasSize(1);
    ILoggingEvent event = events.get(0);
    assertThat(event.getMessage()).isEqualTo("log message 1");
    assertThat(event.getMDCPropertyMap().get("trace_id")).isNull();
    assertThat(event.getMDCPropertyMap().get("span_id")).isNull();
    assertThat(event.getMDCPropertyMap().get("trace_flags")).isNull();
    assertThat(event.getMDCPropertyMap().get("service.name")).isEqualTo("unknown_service:java");
    assertThat(event.getMDCPropertyMap().get("telemetry.sdk.language")).isEqualTo("java");
  }

  @Test
  void resourceAttributesWithExistingTraceId() {
    MDC.put("trace_id", "application-trace");
    MDC.put("span_id", "application-span");
    MDC.put("trace_flags", "application-flags");
    try {
      logger.info("log message 1");
      listAppender.list.forEach(ILoggingEvent::prepareForDeferredProcessing);
    } finally {
      MDC.clear();
    }

    assertThat(listAppender.list)
        .singleElement()
        .satisfies(event ->
            assertThat(event.getMDCPropertyMap())
                .containsEntry("trace_id", "application-trace")
                .containsEntry("span_id", "application-span")
                .containsEntry("trace_flags", "application-flags")
                .containsEntry("service.name", "unknown_service:java")
                .containsEntry("telemetry.sdk.language", "java"));
  }

  @Test
  void eventWithoutCapturedContextHasResourceAttributes() {
    MDC.put("trace_id", "application-trace");
    try {
      ILoggingEvent event =
          new LoggingEvent(
              Logger.class.getName(), (Logger) logger, Level.INFO, "message", null, null);
      assertThat(event.getMDCPropertyMap())
          .containsEntry("trace_id", "application-trace")
          .containsEntry("service.name", "unknown_service:java")
          .containsEntry("telemetry.sdk.language", "java")
          .doesNotContainKeys("span_id", "trace_flags");
    } finally {
      MDC.clear();
    }

    testing.runWithSpan(
        "current span",
        () -> {
          ILoggingEvent event =
              new LoggingEvent(
                  Logger.class.getName(), (Logger) logger, Level.INFO, "message", null, null);
          assertThat(event.getMDCPropertyMap())
              .containsEntry("service.name", "unknown_service:java")
              .containsEntry("telemetry.sdk.language", "java")
              .doesNotContainKeys("trace_id", "span_id", "trace_flags");
        });
  }
}
