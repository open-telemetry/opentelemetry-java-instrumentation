/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.logback.v1_0;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.spi.ILoggingEvent;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.instrumentation.logback.mdc.v1_0.AbstractLogbackTest;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.util.List;
import java.util.Map;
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
  void resourceAttributesWithPartialCorrelation() {
    Span span =
        testing.runWithSpan(
            "partial correlation",
            () -> {
              MDC.put("span_id", "application-value");
              try {
                logger.info("partial correlation");
              } finally {
                MDC.remove("span_id");
              }
              return Span.current();
            });

    assertThat(span.getSpanContext().isValid()).isTrue();
    Map<String, String> contextData = listAppender.list.get(0).getMDCPropertyMap();
    assertThat(contextData)
        .containsEntry("span_id", "application-value")
        .containsEntry("service.name", "unknown_service:java")
        .containsEntry("telemetry.sdk.language", "java")
        .doesNotContainKeys("trace_id", "trace_flags");
  }
}
