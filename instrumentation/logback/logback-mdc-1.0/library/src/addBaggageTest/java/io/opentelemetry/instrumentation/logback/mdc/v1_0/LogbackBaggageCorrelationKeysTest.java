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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

class LogbackBaggageCorrelationKeysTest {

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void baggageOverwritesApplicationValuesButNotCorrelationKeys(boolean hasTraceId) {
    Logger logger = (Logger) LoggerFactory.getLogger("test");
    OpenTelemetryAppender otelAppender = (OpenTelemetryAppender) logger.getAppender("OTEL");
    otelAppender.setSpanIdKey("baggage.span");
    otelAppender.setTraceFlagsKey("baggage.flags");
    ListAppender<ILoggingEvent> listAppender =
        (ListAppender<ILoggingEvent>) otelAppender.getAppender("LIST");
    listAppender.list.clear();

    if (hasTraceId) {
      MDC.put("trace_id", "application-trace");
    }
    MDC.put("baggage.other", "application-other");
    MDC.put("baggage.null", null);
    try (Scope ignored =
        Baggage.builder()
            .put("span", "baggage-span")
            .put("flags", "baggage-flags")
            .put("other", "other-value")
            .put("null", "baggage-value")
            .build()
            .makeCurrent()) {
      logger.info("message");
      listAppender.list.forEach(ILoggingEvent::prepareForDeferredProcessing);
      assertThat(MDC.get("baggage.other")).isEqualTo("application-other");
      assertThat(MDC.getCopyOfContextMap().containsKey("baggage.null")).isTrue();
    } finally {
      MDC.clear();
      otelAppender.setSpanIdKey("span_id");
      otelAppender.setTraceFlagsKey("trace_flags");
    }

    assertThat(listAppender.list)
        .singleElement()
        .satisfies(event ->
            assertThat(event.getMDCPropertyMap())
                .containsEntry("baggage.other", "other-value")
                .containsEntry("baggage.null", "baggage-value")
                .satisfies(mdc -> {
                  if (hasTraceId) {
                    assertThat(mdc).containsEntry("trace_id", "application-trace");
                  } else {
                    assertThat(mdc).doesNotContainKey("trace_id");
                  }
                })
                .doesNotContainKeys("baggage.span", "baggage.flags"));
  }
}
