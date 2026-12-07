/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.log4j.contextdata.v2_7;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.log4j.contextdata.ListAppender;
import io.opentelemetry.instrumentation.log4j.contextdata.Log4j2BaggageTest;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.ThreadContext;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class Log4j27BaggageTest extends Log4j2BaggageTest {
  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Override
  public InstrumentationExtension getInstrumentationExtension() {
    return testing;
  }

  @ParameterizedTest
  @CsvSource({"trace_id, false", "span_id, true", "trace_flags, true"})
  void existingCorrelationKeyPreservesBaggageBehavior(String key, boolean baggageExpected) {
    ThreadContext.put(key, "application-value");
    Baggage baggage = Baggage.builder().put("key", "value").build();
    try (Scope ignored = baggage.makeCurrent()) {
      testing.runWithSpan("test", () -> LogManager.getLogger("TestLogger").info("message"));
    } finally {
      ThreadContext.clearAll();
    }

    assertThat(ListAppender.get().getEvents())
        .satisfiesExactly(event -> {
          assertThat(event.getContextData()).containsEntry(key, "application-value");
          assertThat(event.getContextData().get("baggage.key"))
              .isEqualTo(baggageExpected ? "value" : null);
        });
  }
}
