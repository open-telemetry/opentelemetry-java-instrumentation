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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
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
    MDC.put("baggage.trace", "application-trace");
    MDC.put("service.name", "application-service");
    try {
      try (Scope ignored =
          Baggage.builder()
              .put("trace", "baggage-trace")
              .put("span", "baggage-span")
              .put("flags", "baggage-flags")
              .put("collision", "baggage-value")
              .put("missing-collision", "baggage-value")
              .put("other", "other-value")
              .build()
              .makeCurrent()) {
        logger.info("with baggage");
      }
      logger.info("without baggage");
      listAppender.list.forEach(ILoggingEvent::prepareForDeferredProcessing);
      assertThat(MDC.get("baggage.trace")).isEqualTo("application-trace");
      assertThat(MDC.get("service.name")).isEqualTo("application-service");
    } finally {
      MDC.clear();
    }

    assertThat(listAppender.list)
        .satisfiesExactly(
            event ->
                assertThat(event.getMDCPropertyMap())
                    .containsEntry("baggage.trace", "application-trace")
                    .containsEntry("baggage.collision", "baggage-value")
                    .containsEntry("baggage.missing-collision", "baggage-value")
                    .containsEntry("baggage.other", "other-value")
                    .containsEntry("service.name", "unknown_service:java")
                    .containsEntry("telemetry.sdk.language", "java")
                    .doesNotContainKeys("baggage.span", "baggage.flags"),
            event ->
                assertThat(event.getMDCPropertyMap())
                    .containsEntry("baggage.trace", "application-trace")
                    .containsEntry("baggage.collision", "resource-value")
                    .containsEntry("baggage.missing-collision", "resource-missing")
                    .containsEntry("service.name", "unknown_service:java")
                    .containsEntry("telemetry.sdk.language", "java")
                    .doesNotContainKeys("baggage.span", "baggage.flags"));
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = "application-service")
  void enrichmentOverwritesApplicationMdcWithoutExistingTraceId(String serviceName) {
    MDC.put("service.name", serviceName);
    MDC.put("baggage.collision", "application-baggage");
    MDC.put("baggage.null", null);
    try (Scope ignored =
        Baggage.builder()
            .put("trace", "baggage-trace")
            .put("span", "baggage-span")
            .put("flags", "baggage-flags")
            .put("collision", "baggage-value")
            .put("null", "baggage-value")
            .put("new", "new-value")
            .put("missing-collision", "baggage-value")
            .build()
            .makeCurrent()) {
      logger.info("application values");
      assertThat(MDC.get("service.name")).isEqualTo(serviceName);
      assertThat(MDC.get("baggage.collision")).isEqualTo("application-baggage");
      assertThat(MDC.getCopyOfContextMap().containsKey("baggage.null")).isTrue();
      MDC.remove("baggage.collision");
      logger.info("missing collision");
      listAppender.list.forEach(ILoggingEvent::prepareForDeferredProcessing);
    } finally {
      MDC.clear();
    }

    assertThat(listAppender.list)
        .satisfiesExactly(
            event ->
                assertThat(event.getMDCPropertyMap())
                    .containsEntry("service.name", "unknown_service:java")
                    .containsEntry("telemetry.sdk.language", "java")
                    .containsEntry("baggage.collision", "baggage-value")
                    .containsEntry("baggage.null", "baggage-value")
                    .containsEntry("baggage.new", "new-value")
                    .containsEntry("baggage.missing-collision", "baggage-value")
                    .doesNotContainKeys("baggage.trace", "baggage.span", "baggage.flags"),
            event ->
                assertThat(event.getMDCPropertyMap())
                    .containsEntry("service.name", "unknown_service:java")
                    .containsEntry("telemetry.sdk.language", "java")
                    .containsEntry("baggage.collision", "baggage-value")
                    .containsEntry("baggage.null", "baggage-value")
                    .containsEntry("baggage.new", "new-value")
                    .containsEntry("baggage.missing-collision", "baggage-value")
                    .doesNotContainKeys("baggage.trace", "baggage.span", "baggage.flags"));
  }
}
