/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.log4j.contextdata.v2_17;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.instrumentation.log4j.contextdata.ListAppender;
import io.opentelemetry.instrumentation.log4j.contextdata.Log4j2Test;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.javaagent.bootstrap.internal.ConfiguredResourceAttributesHolder;
import java.util.Map;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.ThreadContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class LibraryLog4j2Test extends Log4j2Test {
  @RegisterExtension
  private static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @Override
  public InstrumentationExtension getInstrumentationExtension() {
    return testing;
  }

  @Test
  void preservesApplicationResourceValues() {
    OpenTelemetryContextDataProvider provider = new OpenTelemetryContextDataProvider();
    Map<String, String> resources = ConfiguredResourceAttributesHolder.getResourceAttributes();
    resources.put("resource.collision", "resource value");
    resources.put("resource.other", "other resource value");
    ThreadContext.put("resource.collision", "application value");
    try {
      assertThat(provider.supplyContextData()).doesNotContainKey("resource.collision");
      LogManager.getLogger("TestLogger").info("no span");
      ThreadContext.put("trace_id", "application trace");
      testing.runWithSpan(
          "test",
          () -> {
            assertThat(provider.supplyContextData()).doesNotContainKey("resource.collision");
            LogManager.getLogger("TestLogger").info("with trace");
          });
      ThreadContext.remove("trace_id");
      Span span =
          testing.runWithSpan(
              "test",
              () -> {
                assertThat(provider.supplyContextData()).doesNotContainKey("resource.collision");
                LogManager.getLogger("TestLogger").info("with span");
                return Span.current();
              });
      ThreadContext.clearAll();
      LogManager.getLogger("TestLogger").info("no collision");

      assertThat(ListAppender.get().getEvents())
          .satisfiesExactly(
              event -> {
                assertThat(event.getContextData())
                    .containsEntry("resource.collision", "application value")
                    .containsEntry("resource.other", "other resource value");
              },
              event -> {
                assertThat(event.getContextData())
                    .containsEntry("trace_id", "application trace")
                    .doesNotContainKey("span_id")
                    .containsEntry("resource.collision", "application value")
                    .containsEntry("resource.other", "other resource value");
              },
              event -> {
                assertThat(event.getContextData())
                    .containsEntry("trace_id", span.getSpanContext().getTraceId())
                    .containsEntry("span_id", span.getSpanContext().getSpanId())
                    .containsEntry("trace_flags", span.getSpanContext().getTraceFlags().asHex())
                    .containsEntry("resource.collision", "application value")
                    .containsEntry("resource.other", "other resource value");
              },
              event -> {
                assertThat(event.getContextData())
                    .containsEntry("resource.collision", "resource value")
                    .containsEntry("resource.other", "other resource value");
              });
    } finally {
      ThreadContext.clearAll();
      resources.remove("resource.collision");
      resources.remove("resource.other");
    }
  }
}
