/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.log4j.contextdata.v2_17;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.log4j.contextdata.ListAppender;
import io.opentelemetry.instrumentation.log4j.contextdata.Log4j2BaggageTest;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.ThreadContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class AutoLog4jBaggageTest extends Log4j2BaggageTest {
  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Override
  public InstrumentationExtension getInstrumentationExtension() {
    return testing;
  }

  @Test
  void baggageAndResourcesOverwriteApplicationContextWithoutChangingIt() {
    Logger logger = LogManager.getLogger("TestLogger");
    ThreadContext.put("trace_id", "application-trace");
    ThreadContext.put("span_id", "application-span");
    ThreadContext.put("trace_flags", "application-flags");
    ThreadContext.put("baggage.shared", "application-baggage");
    ThreadContext.put("service.name", "application-service");
    Baggage baggage = Baggage.builder().put("shared", "baggage-value").build();
    try (Scope ignored = baggage.makeCurrent()) {
      testing.runWithSpan("test", () -> logger.info("with baggage"));
      assertThat(ThreadContext.get("trace_id")).isEqualTo("application-trace");
      assertThat(ThreadContext.get("span_id")).isEqualTo("application-span");
      assertThat(ThreadContext.get("trace_flags")).isEqualTo("application-flags");
      assertThat(ThreadContext.get("baggage.shared")).isEqualTo("application-baggage");
      assertThat(ThreadContext.get("service.name")).isEqualTo("application-service");
    } finally {
      ThreadContext.clearAll();
    }

    assertThat(ListAppender.get().getEvents())
        .satisfiesExactly(event ->
            assertThat(event.getContextData())
                .containsEntry("trace_id", "application-trace")
                .containsEntry("span_id", "application-span")
                .containsEntry("trace_flags", "application-flags")
                .containsEntry("baggage.shared", "baggage-value")
                .containsEntry("service.name", "unknown_service:java"));
  }
}
