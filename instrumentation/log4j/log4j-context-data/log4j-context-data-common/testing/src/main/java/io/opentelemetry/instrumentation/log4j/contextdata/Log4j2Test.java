/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.log4j.contextdata;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.ThreadContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public abstract class Log4j2Test {
  protected abstract InstrumentationExtension getInstrumentationExtension();

  @BeforeEach
  void setUp() {
    ListAppender.get().clearEvents();
  }

  boolean expectBaggage() {
    return false;
  }

  boolean expectLoggingKeys() {
    return false;
  }

  private String getLoggingKey(String key) {
    return expectLoggingKeys() ? key + "_test" : key;
  }

  @Test
  void testNoIdsWhenNoSpan() {
    Logger logger = LogManager.getLogger("TestLogger");

    Baggage baggage = Baggage.empty().toBuilder().put("baggage_key", "baggage_value").build();
    try (Scope ignored = baggage.makeCurrent()) {
      logger.info("log message 1");
      logger.info("log message 2");
    }

    List<ListAppender.LoggedEvent> events = ListAppender.get().getEvents();

    assertThat(events)
        .satisfiesExactly(
            event -> {
              assertThat(event.getMessage()).isEqualTo("log message 1");
              assertThat(event.getContextData().get(getLoggingKey("trace_id"))).isNull();
              assertThat(event.getContextData().get(getLoggingKey("span_id"))).isNull();
              assertThat(event.getContextData().get(getLoggingKey("trace_flags"))).isNull();
              assertThat(event.getContextData().get("baggage.baggage_key"))
                  .isEqualTo(expectBaggage() ? "baggage_value" : null);
            },
            event -> {
              assertThat(event.getMessage()).isEqualTo("log message 2");
              assertThat(event.getContextData().get(getLoggingKey("trace_id"))).isNull();
              assertThat(event.getContextData().get(getLoggingKey("span_id"))).isNull();
              assertThat(event.getContextData().get(getLoggingKey("trace_flags"))).isNull();
              assertThat(event.getContextData().get("baggage.baggage_key"))
                  .isEqualTo(expectBaggage() ? "baggage_value" : null);
            });
  }

  @Test
  void testIdsWhenSpan() {
    Logger logger = LogManager.getLogger("TestLogger");

    Baggage baggage = Baggage.empty().toBuilder().put("baggage_key", "baggage_value").build();
    AtomicReference<Span> spanParent = new AtomicReference<>();
    AtomicReference<Span> spanChild = new AtomicReference<>();
    try (Scope ignored = baggage.makeCurrent()) {
      getInstrumentationExtension()
          .runWithSpan(
              "test",
              () -> {
                spanParent.set(Span.current());
                logger.info("log span parent");

                getInstrumentationExtension()
                    .runWithSpan(
                        "test-child",
                        () -> {
                          logger.info("log span child");
                          spanChild.set(Span.current());
                        });
              });
    }

    logger.info("log message 2");

    Span span2 =
        getInstrumentationExtension()
            .runWithSpan(
                "test 2",
                () -> {
                  logger.info("log message 3");
                  return Span.current();
                });

    List<ListAppender.LoggedEvent> events = ListAppender.get().getEvents();

    assertThat(events)
        .satisfiesExactly(
            event -> {
              assertThat(event.getMessage()).isEqualTo("log span parent");
              assertThat(event.getContextData().get(getLoggingKey("trace_id")))
                  .isEqualTo(spanParent.get().getSpanContext().getTraceId());
              assertThat(event.getContextData().get(getLoggingKey("span_id")))
                  .isEqualTo(spanParent.get().getSpanContext().getSpanId());
              assertThat(event.getContextData().get(getLoggingKey("trace_flags")))
                  .isEqualTo(spanParent.get().getSpanContext().getTraceFlags().asHex());
              assertThat(event.getContextData().get("baggage.baggage_key"))
                  .isEqualTo(expectBaggage() ? "baggage_value" : null);
            },
            event -> {
              assertThat(event.getMessage()).isEqualTo("log span child");
              assertThat(event.getContextData().get(getLoggingKey("trace_id")))
                  .isEqualTo(spanChild.get().getSpanContext().getTraceId());
              assertThat(event.getContextData().get(getLoggingKey("span_id")))
                  .isEqualTo(spanChild.get().getSpanContext().getSpanId());
              assertThat(event.getContextData().get(getLoggingKey("trace_flags")))
                  .isEqualTo(spanChild.get().getSpanContext().getTraceFlags().asHex());
              assertThat(event.getContextData().get("baggage.baggage_key"))
                  .isEqualTo(expectBaggage() ? "baggage_value" : null);
            },
            event -> {
              assertThat(event.getMessage()).isEqualTo("log message 2");
              assertThat(event.getContextData().get(getLoggingKey("trace_id"))).isNull();
              assertThat(event.getContextData().get(getLoggingKey("span_id"))).isNull();
              assertThat(event.getContextData().get(getLoggingKey("trace_flags"))).isNull();
              assertThat(event.getContextData().get("baggage.baggage_key")).isNull();
            },
            event -> {
              assertThat(event.getMessage()).isEqualTo("log message 3");
              assertThat(event.getContextData().get(getLoggingKey("trace_id")))
                  .isEqualTo(span2.getSpanContext().getTraceId());
              assertThat(event.getContextData().get(getLoggingKey("span_id")))
                  .isEqualTo(span2.getSpanContext().getSpanId());
              assertThat(event.getContextData().get(getLoggingKey("trace_flags")))
                  .isEqualTo(span2.getSpanContext().getTraceFlags().asHex());
              assertThat(event.getContextData().get("baggage.baggage_key")).isNull();
            });
  }

  @Test
  void testNoOverrideTraceId() {
    Logger logger = LogManager.getLogger("TestLogger");

    ThreadContext.put(getLoggingKey("trace_id"), "test_traceId");
    ThreadContext.put(getLoggingKey("span_id"), "test_spanId");
    ThreadContext.put(getLoggingKey("trace_flags"), "test_traceFlag");
    List<ListAppender.LoggedEvent> events;
    try {
      getInstrumentationExtension()
          .runWithSpan(
              "test",
              () -> {
                logger.info("log span parent");
              });
      events = ListAppender.get().getEvents();
    } finally {
      ThreadContext.clearAll();
    }
    assertThat(events)
        .satisfiesExactly(event -> {
          assertThat(event.getMessage()).isEqualTo("log span parent");
          assertThat(event.getContextData().get(getLoggingKey("trace_id")))
              .isEqualTo("test_traceId");
          assertThat(event.getContextData().get(getLoggingKey("span_id"))).isEqualTo("test_spanId");
          assertThat(event.getContextData().get(getLoggingKey("trace_flags")))
              .isEqualTo("test_traceFlag");
        });
  }

  @Test
  void testPartialCorrelationKeys() {
    String[] keys = {
      getLoggingKey("trace_id"), getLoggingKey("span_id"), getLoggingKey("trace_flags")
    };
    Logger logger = LogManager.getLogger("TestLogger");
    Baggage baggage = Baggage.builder().put("key", "value").build();
    try (Scope ignored = baggage.makeCurrent()) {
      for (String key : keys) {
        ThreadContext.put(key, "application-value");
        ThreadContext.put("unrelated", "unrelated-value");
        try {
          getInstrumentationExtension().runWithSpan("test", () -> logger.info("with span"));
          logger.info("without span");
        } finally {
          ThreadContext.clearAll();
        }
      }
    }

    List<ListAppender.LoggedEvent> events = ListAppender.get().getEvents();
    assertThat(events).hasSize(6);
    for (int i = 0; i < keys.length; i++) {
      for (int eventIndex = 0; eventIndex < 2; eventIndex++) {
        Map<String, String> data = events.get(i * 2 + eventIndex).getContextData();
        assertThat(data).containsEntry("unrelated", "unrelated-value");
        for (int keyIndex = 0; keyIndex < keys.length; keyIndex++) {
          if (keyIndex == i) {
            assertThat(data).containsEntry(keys[keyIndex], "application-value");
          } else {
            assertThat(data).doesNotContainKey(keys[keyIndex]);
          }
        }
        assertThat(data.get("baggage.key")).isEqualTo(expectBaggage() ? "value" : null);
      }
    }
  }

  @Test
  void baggageWithExistingTraceId() {
    Logger logger = LogManager.getLogger("TestLogger");
    Baggage baggage =
        Baggage.builder().put("existing", "from-baggage").put("new", "new-value").build();
    ThreadContext.put(getLoggingKey("trace_id"), "application-trace");
    ThreadContext.put("baggage.existing", "application-value");
    try (Scope ignored = baggage.makeCurrent()) {
      logger.info("without span");
      getInstrumentationExtension().runWithSpan("test", () -> logger.info("with span"));
      assertThat(ThreadContext.get("baggage.new")).isNull();
    } finally {
      ThreadContext.clearAll();
    }

    assertThat(ListAppender.get().getEvents())
        .satisfiesExactly(
            event -> assertBaggageWithExistingTraceId(event, "without span"),
            event -> assertBaggageWithExistingTraceId(event, "with span"));
  }

  private void assertBaggageWithExistingTraceId(ListAppender.LoggedEvent event, String message) {
    assertThat(event.getMessage()).isEqualTo(message);
    assertThat(event.getContextData())
        .containsEntry(getLoggingKey("trace_id"), "application-trace")
        .containsEntry("baggage.existing", "application-value")
        .doesNotContainKeys(getLoggingKey("span_id"), getLoggingKey("trace_flags"));
    assertThat(event.getContextData().get("baggage.new"))
        .isEqualTo(expectBaggage() ? "new-value" : null);
  }
}
