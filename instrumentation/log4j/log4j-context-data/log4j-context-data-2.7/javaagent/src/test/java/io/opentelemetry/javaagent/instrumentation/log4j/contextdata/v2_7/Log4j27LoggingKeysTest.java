/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.log4j.contextdata.v2_7;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.instrumentation.log4j.contextdata.ListAppender;
import io.opentelemetry.instrumentation.log4j.contextdata.Log4j2LoggingKeysTest;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.ThreadContext;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class Log4j27LoggingKeysTest extends Log4j2LoggingKeysTest {
  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Override
  public InstrumentationExtension getInstrumentationExtension() {
    return testing;
  }

  @ParameterizedTest
  @ValueSource(strings = {"trace_id_test", "span_id_test", "trace_flags_test"})
  void existingCorrelationKeyPreventsAddingTraceGroup(String key) {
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
              .doesNotContainKeys(
                  key.equals("trace_id_test") ? "span_id_test" : "trace_id_test",
                  key.equals("trace_flags_test") ? "span_id_test" : "trace_flags_test");
        });
  }
}
