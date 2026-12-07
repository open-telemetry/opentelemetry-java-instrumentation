/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.log4j.contextdata.v2_7;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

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

  @ParameterizedTest
  @ValueSource(strings = {"trace_id", "span_id", "trace_flags"})
  void existingCorrelationKeyStillAddsResourceAttributes(String key) {
    ThreadContext.put(key, "application-value");
    try {
      testing.runWithSpan("test", () -> LogManager.getLogger("TestLogger").info("message"));
    } finally {
      ThreadContext.clearAll();
    }

    assertThat(ListAppender.get().getEvents())
        .satisfiesExactly(event -> {
          assertThat(event.getContextData())
              .containsEntry(key, "application-value")
              .containsEntry("service.name", "unknown_service:java")
              .containsEntry("telemetry.sdk.language", "java");
        });
  }
}
