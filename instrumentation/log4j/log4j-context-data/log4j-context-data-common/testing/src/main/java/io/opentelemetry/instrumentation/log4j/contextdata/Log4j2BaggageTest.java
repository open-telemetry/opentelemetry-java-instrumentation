/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.log4j.contextdata;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.ThreadContext;
import org.junit.jupiter.api.Test;

public abstract class Log4j2BaggageTest extends Log4j2Test {
  @Override
  boolean expectBaggage() {
    return true;
  }

  @Test
  void filtersBaggageByKey() {
    Logger logger = LogManager.getLogger("TestLogger");
    Baggage baggage =
        Baggage.builder()
            .put("request.a", "included")
            .put("request.x", "excluded")
            .put("request.abc", "not-matched")
            .put("Request.a", "different-case")
            .put("other", "not-matched")
            .build();
    try (Scope ignored = baggage.makeCurrent()) {
      logger.info("with baggage");
    }

    assertThat(ListAppender.get().getEvents())
        .satisfiesExactly(
            event ->
                assertThat(event.getContextData())
                    .containsEntry("baggage.request.a", "included")
                    .doesNotContainKeys(
                        "baggage.request.x",
                        "baggage.request.abc",
                        "baggage.Request.a",
                        "baggage.other"));
  }

  @Test
  void baggageAndResourceCollisionsLeaveThreadContextUnchanged() {
    boolean javaagent = getInstrumentationExtension() instanceof AgentInstrumentationExtension;
    Logger logger = LogManager.getLogger("TestLogger");
    ThreadContext.put("trace_id", "application-trace");
    ThreadContext.put("span_id", "application-span");
    ThreadContext.put("trace_flags", "application-flags");
    ThreadContext.put("baggage.shared", "application-baggage");
    ThreadContext.put("service.name", "application-service");
    Baggage baggage = Baggage.builder().put("shared", "baggage-value").build();
    try (Scope ignored = baggage.makeCurrent()) {
      getInstrumentationExtension().runWithSpan("test", () -> logger.info("with baggage"));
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
                .containsEntry(
                    "baggage.shared", javaagent ? "baggage-value" : "application-baggage")
                .containsEntry(
                    "service.name", javaagent ? "unknown_service:java" : "application-service"));
  }
}
