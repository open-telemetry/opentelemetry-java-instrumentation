/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.log4j.contextdata.v2_7;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.log4j.contextdata.ListAppender;
import io.opentelemetry.instrumentation.log4j.contextdata.Log4j2Test;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.util.List;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.ThreadContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class Log4j27Test extends Log4j2Test {
  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Override
  public InstrumentationExtension getInstrumentationExtension() {
    return testing;
  }

  @Test
  void testResourceAttributes() {
    Logger logger = LogManager.getLogger("TestLogger");

    logger.info("log message 1");

    List<ListAppender.LoggedEvent> events = ListAppender.get().getEvents();

    assertThat(events)
        .satisfiesExactly(event -> {
          assertThat(event.getMessage()).isEqualTo("log message 1");
          assertThat(event.getContextData().get("trace_id")).isNull();
          assertThat(event.getContextData().get("span_id")).isNull();
          assertThat(event.getContextData().get("service.name")).isEqualTo("unknown_service:java");
          assertThat(event.getContextData().get("telemetry.sdk.language")).isEqualTo("java");
        });
  }

  @Test
  void preservesThreadContextValueWhenBaggageCaptureIsDisabled() {
    Logger logger = LogManager.getLogger("TestLogger");
    Baggage baggage = Baggage.builder().put("shared", "baggage-value").build();
    ThreadContext.put("baggage.shared", "application-baggage");
    ThreadContext.put("log4j.test.unselected", "application-resource");
    SpanContext spanContext;
    try (Scope ignored = baggage.makeCurrent()) {
      spanContext =
          testing.runWithSpan(
              "test",
              () -> {
                logger.info("with baggage disabled");
                return Span.current().getSpanContext();
              });
      assertThat(ThreadContext.get("baggage.shared")).isEqualTo("application-baggage");
      assertThat(ThreadContext.get("log4j.test.unselected")).isEqualTo("application-resource");
    } finally {
      ThreadContext.clearAll();
    }

    assertThat(ListAppender.get().getEvents())
        .satisfiesExactly(event ->
            assertThat(event.getContextData())
                .containsEntry("trace_id", spanContext.getTraceId())
                .containsEntry("span_id", spanContext.getSpanId())
                .containsEntry("trace_flags", spanContext.getTraceFlags().asHex())
                .containsEntry("baggage.shared", "application-baggage")
                .containsEntry("log4j.test.unselected", "application-resource"));
  }

  @Test
  void spanReplacesOrphanedCorrelationFields() {
    Logger logger = LogManager.getLogger("TestLogger");
    ThreadContext.put("span_id", "orphan-span");
    ThreadContext.put("trace_flags", "orphan-flags");
    try {
      testing.runWithSpan(
          "test",
          () -> {
            Span span = Span.current();
            logger.info("with span");
            assertThat(ListAppender.get().getEvents())
                .satisfiesExactly(event -> {
                  assertThat(event.getContextData())
                      .containsEntry("trace_id", span.getSpanContext().getTraceId())
                      .containsEntry("span_id", span.getSpanContext().getSpanId())
                      .containsEntry("trace_flags", span.getSpanContext().getTraceFlags().asHex());
                });
          });
    } finally {
      ThreadContext.clearAll();
    }
  }
}
