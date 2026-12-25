/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.log4j.contextdata.v2_17.autoconfigure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.instrumentation.log4j.contextdata.Log4j2BaggageTest;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import java.util.Map;
import org.apache.logging.log4j.ThreadContext;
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
  void emptyContextDataFallbackIsReadOnly() {
    String traceIdKey = getLoggingKey("trace_id");
    ThreadContext.put(traceIdKey, "application-trace");
    try {
      testing.runWithSpan(
          "test",
          () -> {
            OpenTelemetryContextDataProvider provider = new OpenTelemetryContextDataProvider();
            Map<String, String> contextData = provider.supplyContextData();
            assertThat(contextData).isEmpty();
            assertThatThrownBy(() -> contextData.put("injected", "value"))
                .isInstanceOf(UnsupportedOperationException.class);
            assertThat(provider.supplyContextData()).doesNotContainKey("injected");
          });
    } finally {
      ThreadContext.clearAll();
    }
  }

  @Test
  void providerSuppliesSpanWithOrphanedCorrelationFields() {
    ThreadContext.put(getLoggingKey("span_id"), "orphan-span");
    ThreadContext.put(getLoggingKey("trace_flags"), "orphan-flags");
    try {
      testing.runWithSpan(
          "test",
          () -> {
            Span span = Span.current();
            assertThat(new OpenTelemetryContextDataProvider().supplyContextData())
                .containsEntry(getLoggingKey("trace_id"), span.getSpanContext().getTraceId())
                .containsEntry(getLoggingKey("span_id"), span.getSpanContext().getSpanId())
                .containsEntry(
                    getLoggingKey("trace_flags"), span.getSpanContext().getTraceFlags().asHex());
          });
    } finally {
      ThreadContext.clearAll();
    }
  }
}
