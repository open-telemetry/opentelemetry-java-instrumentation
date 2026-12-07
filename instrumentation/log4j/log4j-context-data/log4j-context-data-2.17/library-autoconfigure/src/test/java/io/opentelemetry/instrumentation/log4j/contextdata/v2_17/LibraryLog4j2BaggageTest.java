/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.log4j.contextdata.v2_17;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.log4j.contextdata.ListAppender;
import io.opentelemetry.instrumentation.log4j.contextdata.Log4j2BaggageTest;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.ThreadContext;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.spi.ObjectThreadContextMap;
import org.apache.logging.log4j.spi.ReadOnlyThreadContextMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class LibraryLog4j2BaggageTest extends Log4j2BaggageTest {
  @RegisterExtension
  private static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @Override
  public InstrumentationExtension getInstrumentationExtension() {
    return testing;
  }

  @Test
  void preservesApplicationBaggage() {
    Baggage baggage = Baggage.builder().put("collision", "otel").put("other", "other").build();
    ReadOnlyThreadContextMap threadContextMap = ThreadContext.getThreadContextMap();
    Object applicationValue;
    if (threadContextMap instanceof ObjectThreadContextMap) {
      applicationValue = 123;
      ((ObjectThreadContextMap) threadContextMap).putValue("baggage.collision", applicationValue);
    } else {
      applicationValue = "application";
      ThreadContext.put("baggage.collision", (String) applicationValue);
    }
    Logger logger = (Logger) LogManager.getLogger("TestLogger");
    AtomicReference<Object> eventValue = new AtomicReference<>();
    AbstractAppender appender =
        new AbstractAppender("rawEvent", null, null, true, Property.EMPTY_ARRAY) {
          @Override
          public void append(LogEvent event) {
            eventValue.set(event.getContextData().getValue("baggage.collision"));
          }
        };
    appender.start();
    logger.addAppender(appender);
    try (Scope ignored = baggage.makeCurrent()) {
      OpenTelemetryContextDataProvider provider = new OpenTelemetryContextDataProvider();
      Span span =
          testing.runWithSpan(
              "test",
              () -> {
                // The event alone can hide a collision, depending on provider order.
                assertThat(provider.supplyContextData()).doesNotContainKey("baggage.collision");
                logger.info("collision");
                return Span.current();
              });
      assertThat(eventValue.get()).isEqualTo(applicationValue);
      assertThat(ListAppender.get().getEvents())
          .satisfiesExactly(event -> {
            assertThat(event.getContextData())
                .containsEntry("baggage.collision", applicationValue.toString())
                .containsEntry("baggage.other", "other")
                .containsEntry("trace_id", span.getSpanContext().getTraceId())
                .containsEntry("span_id", span.getSpanContext().getSpanId())
                .containsEntry("trace_flags", span.getSpanContext().getTraceFlags().asHex());
          });
    } finally {
      logger.removeAppender(appender);
      appender.stop();
      ThreadContext.clearAll();
    }
  }
}
