/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.log4j.contextdata;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Scope;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.ThreadContext;
import org.junit.jupiter.api.Test;

public abstract class Log4j2BaggageReservedKeysTest extends Log4j2BaggageTest {
  @Override
  protected boolean expectReservedLoggingKeys() {
    return true;
  }

  @Test
  void correlationKeysAreReservedFromBaggageAndResources() {
    Logger logger = LogManager.getLogger("TestLogger");
    Baggage baggage =
        Baggage.builder()
            .put("trace_id", "baggage-trace")
            .put("span_id", "baggage-span")
            .put("trace_flags", "baggage-flags")
            .build();
    AtomicReference<Span> span = new AtomicReference<>();
    try (Scope ignored = baggage.makeCurrent()) {
      logger.info("without trace");

      ThreadContext.put(getLoggingKey("trace_id"), "application-trace");
      logger.info("with existing trace");

      ThreadContext.remove(getLoggingKey("trace_id"));
      getInstrumentationExtension()
          .runWithSpan(
              "test",
              () -> {
                span.set(Span.current());
                logger.info("with span");
              });
    } finally {
      ThreadContext.clearAll();
    }

    List<ListAppender.LoggedEvent> events = ListAppender.get().getEvents();
    assertThat(events)
        .satisfiesExactly(
            event -> {
              assertThat(event.getMessage()).isEqualTo("without trace");
              assertThat(event.getContextData())
                  .doesNotContainKeys(
                      getLoggingKey("trace_id"),
                      getLoggingKey("span_id"),
                      getLoggingKey("trace_flags"));
            },
            event -> {
              assertThat(event.getMessage()).isEqualTo("with existing trace");
              assertThat(event.getContextData())
                  .containsEntry(getLoggingKey("trace_id"), "application-trace")
                  .doesNotContainKeys(getLoggingKey("span_id"), getLoggingKey("trace_flags"));
            },
            event -> {
              assertThat(event.getMessage()).isEqualTo("with span");
              assertThat(event.getContextData())
                  .containsEntry(
                      getLoggingKey("trace_id"), span.get().getSpanContext().getTraceId())
                  .containsEntry(getLoggingKey("span_id"), span.get().getSpanContext().getSpanId())
                  .containsEntry(
                      getLoggingKey("trace_flags"),
                      span.get().getSpanContext().getTraceFlags().asHex());
            });
  }
}
