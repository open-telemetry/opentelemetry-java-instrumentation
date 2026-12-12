/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.logback.v1_0;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

class LogbackResourceCollisionTest {

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  private final Logger logger = (Logger) LoggerFactory.getLogger("test");
  private ListAppender<ILoggingEvent> listAppender;

  @BeforeEach
  void setUp() {
    listAppender = (ListAppender<ILoggingEvent>) logger.getAppender("LIST");
    listAppender.list.clear();
  }

  @Test
  void baggageTakesPrecedenceOverResourceAndCorrelationKeysRemainAbsent() {
    MDC.put("trace_id", "application-trace");
    try {
      try (Scope ignored =
          Baggage.builder()
              .put("span", "baggage-span")
              .put("flags", "baggage-flags")
              .put("collision", "baggage-value")
              .put("other", "other-value")
              .build()
              .makeCurrent()) {
        logger.info("with baggage");
      }
      logger.info("without baggage");
      listAppender.list.forEach(ILoggingEvent::prepareForDeferredProcessing);
    } finally {
      MDC.clear();
    }

    assertThat(listAppender.list)
        .satisfiesExactly(
            event ->
                assertThat(event.getMDCPropertyMap())
                    .containsEntry("trace_id", "application-trace")
                    .containsEntry("baggage.collision", "baggage-value")
                    .containsEntry("baggage.other", "other-value")
                    .containsEntry("service.name", "unknown_service:java")
                    .containsEntry("telemetry.sdk.language", "java")
                    .doesNotContainKeys("baggage.span", "baggage.flags"),
            event ->
                assertThat(event.getMDCPropertyMap())
                    .containsEntry("trace_id", "application-trace")
                    .containsEntry("baggage.collision", "resource-value")
                    .containsEntry("service.name", "unknown_service:java")
                    .containsEntry("telemetry.sdk.language", "java")
                    .doesNotContainKeys("baggage.span", "baggage.flags"));
  }

  @Test
  void noTraceIdRetainsExistingPrecedence() {
    MDC.put("service.name", "application-service");
    MDC.put("baggage.collision", "application-baggage");
    try (Scope ignored =
        Baggage.builder().put("collision", "baggage-value").build().makeCurrent()) {
      logger.info("message");
      listAppender.list.forEach(ILoggingEvent::prepareForDeferredProcessing);
    } finally {
      MDC.clear();
    }

    assertThat(listAppender.list)
        .singleElement()
        .satisfies(event ->
            assertThat(event.getMDCPropertyMap())
                .containsEntry("service.name", "unknown_service:java")
                .containsEntry("telemetry.sdk.language", "java")
                .containsEntry("baggage.collision", "baggage-value"));
  }
}
