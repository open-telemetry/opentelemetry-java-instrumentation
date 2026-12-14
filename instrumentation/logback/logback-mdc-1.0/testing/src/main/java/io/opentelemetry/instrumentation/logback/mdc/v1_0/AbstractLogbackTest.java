/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.logback.mdc.v1_0;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.read.ListAppender;
import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public abstract class AbstractLogbackTest {

  protected static final Logger logger = LoggerFactory.getLogger("test");

  protected ListAppender<ILoggingEvent> listAppender = new ListAppender<>();

  protected final Baggage baggage =
      Baggage.empty().toBuilder().put("baggage_key", "baggage_value").build();

  @BeforeAll
  void setUp() {
    ch.qos.logback.classic.Logger logbackLogger = (ch.qos.logback.classic.Logger) logger;
    Appender<ILoggingEvent> topLevelListAppender = logbackLogger.getAppender("LIST");
    if (topLevelListAppender != null) {
      // Auto instrumentation test
      listAppender = (ListAppender<ILoggingEvent>) topLevelListAppender;
    } else {
      // Library instrumentation test.
      OpenTelemetryAppender otelAppender =
          (OpenTelemetryAppender) logbackLogger.getAppender("OTEL");
      listAppender = (ListAppender<ILoggingEvent>) otelAppender.getAppender("LIST");
    }
  }

  @BeforeEach
  void setUpData() {
    listAppender.list.clear();
  }

  protected abstract InstrumentationExtension getInstrumentationExtension();

  @Test
  void testNoIdsWhenNoSpan() {
    runWithBaggage(
        baggage,
        () -> {
          logger.info("log message 1");
          logger.info("log message 2");
        });

    List<ILoggingEvent> events = listAppender.list;

    assertThat(events).hasSize(2);
    assertThat(events.get(0).getMessage()).isEqualTo("log message 1");
    assertThat(events.get(0).getMDCPropertyMap())
        .doesNotContainKeys(
            getLoggingKey("trace_id"), getLoggingKey("span_id"), getLoggingKey("trace_flags"));
    assertThat(events.get(0).getMDCPropertyMap().get("baggage.baggage_key"))
        .isEqualTo(expectBaggage() ? "baggage_value" : null);
    assertThat(events.get(0).getCallerData()).isNotNull();

    assertThat(events.get(1).getMessage()).isEqualTo("log message 2");
    assertThat(events.get(1).getMDCPropertyMap())
        .doesNotContainKeys(
            getLoggingKey("trace_id"), getLoggingKey("span_id"), getLoggingKey("trace_flags"));
    assertThat(events.get(1).getMDCPropertyMap().get("baggage.baggage_key"))
        .isEqualTo(expectBaggage() ? "baggage_value" : null);
    assertThat(events.get(1).getCallerData()).isNotNull();
  }

  @Test
  void testIdsWhenSpan() {
    Span span1 = runWithSpanAndBaggage("test", baggage, () -> logger.info("log message 1"));

    logger.info("log message 2");

    Span span2 = runWithSpanAndBaggage("test 2", baggage, () -> logger.info("log message 3"));

    List<ILoggingEvent> events = listAppender.list;

    assertThat(events).hasSize(3);
    assertThat(events.get(0).getMessage()).isEqualTo("log message 1");
    assertThat(events.get(0).getMDCPropertyMap().get(getLoggingKey("trace_id")))
        .isEqualTo(span1.getSpanContext().getTraceId());
    assertThat(events.get(0).getMDCPropertyMap().get(getLoggingKey("span_id")))
        .isEqualTo(span1.getSpanContext().getSpanId());
    assertThat(events.get(0).getMDCPropertyMap().get(getLoggingKey("trace_flags")))
        .isEqualTo(span1.getSpanContext().getTraceFlags().asHex());
    assertThat(events.get(0).getMDCPropertyMap().get("baggage.baggage_key"))
        .isEqualTo(expectBaggage() ? "baggage_value" : null);
    assertThat(events.get(0).getCallerData()).isNotNull();

    assertThat(events.get(1).getMessage()).isEqualTo("log message 2");
    assertThat(events.get(1).getMDCPropertyMap())
        .doesNotContainKeys(
            getLoggingKey("trace_id"),
            getLoggingKey("span_id"),
            getLoggingKey("trace_flags"),
            "baggage.baggage_key");
    assertThat(events.get(1).getCallerData()).isNotNull();

    assertThat(events.get(2).getMessage()).isEqualTo("log message 3");
    assertThat(events.get(2).getMDCPropertyMap().get(getLoggingKey("trace_id")))
        .isEqualTo(span2.getSpanContext().getTraceId());
    assertThat(events.get(2).getMDCPropertyMap().get(getLoggingKey("span_id")))
        .isEqualTo(span2.getSpanContext().getSpanId());
    assertThat(events.get(2).getMDCPropertyMap().get(getLoggingKey("trace_flags")))
        .isEqualTo(span2.getSpanContext().getTraceFlags().asHex());
    assertThat(events.get(2).getMDCPropertyMap().get("baggage.baggage_key"))
        .isEqualTo(expectBaggage() ? "baggage_value" : null);
    assertThat(events.get(2).getCallerData()).isNotNull();
  }

  @Test
  void spanCorrelationReplacesPartialApplicationMdc() {
    MDC.put(getLoggingKey("span_id"), "stale-span");
    MDC.put(getLoggingKey("trace_flags"), null);
    Span span;
    try {
      span = runWithSpanAndBaggage("test", baggage, () -> logger.info("partial correlation"));
      listAppender.list.forEach(ILoggingEvent::prepareForDeferredProcessing);
    } finally {
      MDC.clear();
    }

    assertThat(listAppender.list)
        .singleElement()
        .satisfies(event ->
            assertThat(event.getMDCPropertyMap())
                .containsEntry(getLoggingKey("trace_id"), span.getSpanContext().getTraceId())
                .containsEntry(getLoggingKey("span_id"), span.getSpanContext().getSpanId())
                .containsEntry(
                    getLoggingKey("trace_flags"), span.getSpanContext().getTraceFlags().asHex()));
  }

  @Test
  void baggageEnrichmentWithExistingTraceId() {
    Baggage baggage =
        Baggage.builder()
            .put("existing", "from-baggage")
            .put("new", "new-value")
            .put("null", "baggage-value")
            .build();
    MDC.put(getLoggingKey("trace_id"), "application-trace");
    MDC.put("baggage.existing", "application-value");
    MDC.put("baggage.null", null);
    try {
      runWithBaggage(baggage, () -> logger.info("without span"));
      runWithSpanAndBaggage("test", baggage, () -> logger.info("with span"));
      listAppender.list.forEach(ILoggingEvent::prepareForDeferredProcessing);
      assertThat(MDC.get("baggage.existing")).isEqualTo("application-value");
      assertThat(MDC.getCopyOfContextMap().containsKey("baggage.null")).isTrue();
      assertThat(MDC.get("baggage.new")).isNull();
    } finally {
      MDC.clear();
    }

    assertThat(listAppender.list)
        .extracting(ILoggingEvent::getMessage)
        .containsExactly("without span", "with span");
    assertThat(listAppender.list)
        .allSatisfy(event -> {
          assertThat(event.getMDCPropertyMap())
              .containsEntry(getLoggingKey("trace_id"), "application-trace")
              .containsEntry(
                  "baggage.existing", expectBaggage() ? "from-baggage" : "application-value")
              .containsEntry("baggage.null", expectBaggage() ? "baggage-value" : null)
              .doesNotContainKeys(getLoggingKey("span_id"), getLoggingKey("trace_flags"));
          assertThat(event.getMDCPropertyMap().get("baggage.new"))
              .isEqualTo(expectBaggage() ? "new-value" : null);
        });
  }

  @Test
  void baggageEnrichmentWithoutExistingTraceId() {
    Baggage baggage =
        Baggage.builder()
            .put("existing", "from-baggage")
            .put("null", "baggage-value")
            .put("new", "new-value")
            .build();
    MDC.put("baggage.existing", "application-value");
    MDC.put("baggage.null", null);
    try {
      runWithBaggage(baggage, () -> logger.info("message"));
      listAppender.list.forEach(ILoggingEvent::prepareForDeferredProcessing);
      assertThat(MDC.get("baggage.existing")).isEqualTo("application-value");
      assertThat(MDC.getCopyOfContextMap().containsKey("baggage.null")).isTrue();
    } finally {
      MDC.clear();
    }

    assertThat(listAppender.list)
        .singleElement()
        .satisfies(event -> {
          assertThat(event.getMDCPropertyMap())
              .containsEntry(
                  "baggage.existing", expectBaggage() ? "from-baggage" : "application-value")
              .containsEntry("baggage.null", expectBaggage() ? "baggage-value" : null)
              .satisfies(mdc -> {
                if (expectBaggage()) {
                  assertThat(mdc).containsEntry("baggage.new", "new-value");
                } else {
                  assertThat(mdc).doesNotContainKey("baggage.new");
                }
              });
        });
  }

  void runWithBaggage(Baggage baggage, Runnable runnable) {
    try (Scope unusedScope = baggage.makeCurrent()) {
      runnable.run();
    }
  }

  Span runWithSpanAndBaggage(String spanName, Baggage baggage, Runnable runnable) {
    return getInstrumentationExtension()
        .runWithSpan(
            spanName,
            () -> {
              runWithBaggage(baggage, runnable);
              return Span.current();
            });
  }

  protected boolean expectBaggage() {
    return false;
  }

  protected boolean expectLoggingKeys() {
    return false;
  }

  private String getLoggingKey(String key) {
    return expectLoggingKeys() ? key + "_test" : key;
  }
}
