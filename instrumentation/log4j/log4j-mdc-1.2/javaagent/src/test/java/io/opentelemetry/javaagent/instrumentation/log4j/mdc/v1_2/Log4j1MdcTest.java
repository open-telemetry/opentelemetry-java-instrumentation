/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.log4j.mdc.v1_2;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.util.List;
import org.apache.log4j.LogManager;
import org.apache.log4j.Logger;
import org.apache.log4j.MDC;
import org.apache.log4j.spi.LoggingEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class Log4j1MdcTest {

  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  private static final Logger logger = LogManager.getLogger("TestLogger");
  private static final String TRACE_ID_KEY =
      System.getProperty("otel.instrumentation.common.logging.trace-id-key", "trace_id");
  private static final String SPAN_ID_KEY =
      System.getProperty("otel.instrumentation.common.logging.span-id-key", "span_id");
  private static final String TRACE_FLAGS_KEY =
      System.getProperty("otel.instrumentation.common.logging.trace-flags-key", "trace_flags");

  @BeforeEach
  void cleanup() {
    ListAppender.clearEvents();
  }

  @AfterEach
  void clearMdc() {
    MDC.remove(TRACE_ID_KEY);
    MDC.remove(SPAN_ID_KEY);
    MDC.remove(TRACE_FLAGS_KEY);
    MDC.remove("service.name");
    MDC.remove("missing.resource");
    MDC.remove("ordinary");
  }

  @Test
  void noIdsWhenNoSpan() {
    logger.info("log message 1");
    logger.info("log message 2");

    List<LoggingEvent> events = ListAppender.getEvents();
    assertThat(events)
        .extracting(LoggingEvent::getMessage)
        .containsExactly("log message 1", "log message 2");

    LoggingEvent firstEvent = events.get(0);
    LoggingEvent secondEvent = events.get(1);

    assertThat(firstEvent.getMDC(TRACE_ID_KEY)).isNull();
    assertThat(firstEvent.getMDC(SPAN_ID_KEY)).isNull();
    assertThat(firstEvent.getMDC(TRACE_FLAGS_KEY)).isNull();

    assertThat(secondEvent.getMDC(TRACE_ID_KEY)).isNull();
    assertThat(secondEvent.getMDC(SPAN_ID_KEY)).isNull();
    assertThat(secondEvent.getMDC(TRACE_FLAGS_KEY)).isNull();
  }

  @Test
  void idsWhenSpan() {
    Span span1 =
        testing.runWithSpan(
            "test",
            () -> {
              logger.info("log message 1");
              return Span.current();
            });

    logger.info("log message 2");

    Span span2 =
        testing.runWithSpan(
            "test 2",
            () -> {
              logger.info("log message 3");
              return Span.current();
            });

    List<LoggingEvent> events = ListAppender.getEvents();
    assertThat(events)
        .extracting(LoggingEvent::getMessage)
        .containsExactly("log message 1", "log message 2", "log message 3");

    LoggingEvent firstEvent = events.get(0);
    LoggingEvent secondEvent = events.get(1);
    LoggingEvent thirdEvent = events.get(2);

    assertThat(firstEvent.getMDC(TRACE_ID_KEY)).isEqualTo(span1.getSpanContext().getTraceId());
    assertThat(firstEvent.getMDC(SPAN_ID_KEY)).isEqualTo(span1.getSpanContext().getSpanId());
    assertThat(firstEvent.getMDC(TRACE_FLAGS_KEY))
        .isEqualTo(span1.getSpanContext().getTraceFlags().asHex());

    assertThat(secondEvent.getMDC(TRACE_ID_KEY)).isNull();
    assertThat(secondEvent.getMDC(SPAN_ID_KEY)).isNull();
    assertThat(secondEvent.getMDC(TRACE_FLAGS_KEY)).isNull();

    // this explicit getMDCCopy() call here is to make sure that whole instrumentation is tested
    thirdEvent.getMDCCopy();
    assertThat(thirdEvent.getMDC(TRACE_ID_KEY)).isEqualTo(span2.getSpanContext().getTraceId());
    assertThat(thirdEvent.getMDC(SPAN_ID_KEY)).isEqualTo(span2.getSpanContext().getSpanId());
    assertThat(thirdEvent.getMDC(TRACE_FLAGS_KEY))
        .isEqualTo(span2.getSpanContext().getTraceFlags().asHex());
  }

  @Test
  void resourceAttributes() {
    logger.info("log message 1");

    List<LoggingEvent> events = ListAppender.getEvents();
    assertThat(events).extracting(LoggingEvent::getMessage).containsExactly("log message 1");

    LoggingEvent event = events.get(0);
    assertThat(event.getMDC(TRACE_ID_KEY)).isNull();
    assertThat(event.getMDC(SPAN_ID_KEY)).isNull();
    assertThat(event.getMDC(TRACE_FLAGS_KEY)).isNull();
    assertThat(event.getMDC("service.name")).isEqualTo("unknown_service:java");
    assertThat(event.getMDC("telemetry.sdk.language")).isEqualTo("java");
  }

  @Test
  void resourceValuesOverrideApplicationMdcWithOrWithoutSpan() {
    MDC.put("service.name", "application");
    MDC.put("missing.resource", "application missing");
    MDC.put("ordinary", "application ordinary");
    logger.info("without span");
    testing.runWithSpan("test", () -> logger.info("with span"));

    for (LoggingEvent event : ListAppender.getEvents()) {
      assertThat(event.getMDC("service.name")).isEqualTo("unknown_service:java");
      assertThat(event.getMDC("missing.resource")).isEqualTo("application missing");
      assertThat(event.getMDC("ordinary")).isEqualTo("application ordinary");
      assertThat(event.getMDC("absent")).isNull();
    }
    assertThat(MDC.get("service.name")).isEqualTo("application");
  }

  @Test
  void applicationTraceIdPreservesEntireTuple() {
    MDC.put(TRACE_ID_KEY, "application trace");
    MDC.put(SPAN_ID_KEY, "application span");
    MDC.put("service.name", "application service");
    Span span =
        testing.runWithSpan(
            "test",
            () -> {
              logger.info("message");
              return Span.current();
            });
    LoggingEvent event = ListAppender.getEvents().get(0);
    assertThat(event.getMDC(TRACE_ID_KEY)).isEqualTo("application trace");
    assertThat(event.getMDC(SPAN_ID_KEY)).isEqualTo("application span");
    assertThat(event.getMDC(TRACE_FLAGS_KEY)).isNull();
    assertThat(event.getMDC("service.name")).isEqualTo("unknown_service:java");
    event.getMDCCopy();
    MDC.remove(TRACE_ID_KEY);
    MDC.remove(SPAN_ID_KEY);

    assertThat(event.getMDC("service.name")).isEqualTo("unknown_service:java");
    assertThat(event.getMDC(TRACE_ID_KEY)).isEqualTo("application trace");
    assertThat(event.getMDC(SPAN_ID_KEY)).isEqualTo("application span");
    assertThat(event.getMDC(TRACE_FLAGS_KEY)).isNull();
    assertThat(span.getSpanContext().isValid()).isTrue();
  }

  @Test
  void spanReplacesOrphanedCorrelationFields() {
    MDC.put(SPAN_ID_KEY, "orphan span");
    MDC.put(TRACE_FLAGS_KEY, "orphan flags");
    Span span =
        testing.runWithSpan(
            "test",
            () -> {
              logger.info("message");
              return Span.current();
            });
    LoggingEvent event = ListAppender.getEvents().get(0);
    event.getMDCCopy();
    MDC.remove(SPAN_ID_KEY);
    MDC.remove(TRACE_FLAGS_KEY);

    assertThat(event.getMDC(SPAN_ID_KEY)).isEqualTo(span.getSpanContext().getSpanId());
    assertThat(event.getMDC(TRACE_FLAGS_KEY))
        .isEqualTo(span.getSpanContext().getTraceFlags().asHex());
    assertThat(event.getMDC(TRACE_ID_KEY)).isEqualTo(span.getSpanContext().getTraceId());
  }

  @Test
  void noSpanPreservesOrphanedCorrelationFields() {
    MDC.put(SPAN_ID_KEY, "orphan span");
    MDC.put(TRACE_FLAGS_KEY, "orphan flags");
    logger.info("message");

    LoggingEvent event = ListAppender.getEvents().get(0);
    assertThat(event.getMDC(TRACE_ID_KEY)).isNull();
    assertThat(event.getMDC(SPAN_ID_KEY)).isEqualTo("orphan span");
    assertThat(event.getMDC(TRACE_FLAGS_KEY)).isEqualTo("orphan flags");
  }
}
