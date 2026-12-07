/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.logback.mdc.v1_0;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.context.Scope;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

class LogbackBaggageCorrelationKeysTest {

  @Test
  void baggageDoesNotPopulateCorrelationKeysWithExistingTraceId() {
    Logger logger = (Logger) LoggerFactory.getLogger("test");
    OpenTelemetryAppender otelAppender = (OpenTelemetryAppender) logger.getAppender("OTEL");
    otelAppender.setSpanIdKey("baggage.span");
    otelAppender.setTraceFlagsKey("baggage.flags");
    ListAppender<ILoggingEvent> listAppender =
        (ListAppender<ILoggingEvent>) otelAppender.getAppender("LIST");
    listAppender.list.clear();

    MDC.put("trace_id", "application-trace");
    try (Scope ignored =
        Baggage.builder()
            .put("span", "baggage-span")
            .put("flags", "baggage-flags")
            .put("other", "other-value")
            .build()
            .makeCurrent()) {
      logger.info("message");
      listAppender.list.forEach(ILoggingEvent::prepareForDeferredProcessing);
    } finally {
      MDC.clear();
      otelAppender.setSpanIdKey("span_id");
      otelAppender.setTraceFlagsKey("trace_flags");
    }

    assertThat(listAppender.list)
        .singleElement()
        .satisfies(event ->
            assertThat(event.getMDCPropertyMap())
                .containsEntry("trace_id", "application-trace")
                .containsEntry("baggage.other", "other-value")
                .doesNotContainKeys("baggage.span", "baggage.flags"));
  }
}
