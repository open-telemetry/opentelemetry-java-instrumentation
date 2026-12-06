/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.log4j.contextdata.v2_17;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.log4j.contextdata.ListAppender;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.util.Map;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.ThreadContext;

final class CorrelationKeysTest {
  static void assertPartialKeys(
      InstrumentationExtension testing, boolean expectBaggage, boolean customKeys) {
    String suffix = customKeys ? "_test" : "";
    String[] keys = {"trace_id" + suffix, "span_id" + suffix, "trace_flags" + suffix};
    Baggage baggage = Baggage.builder().put("key", "value").build();
    try (Scope ignored = baggage.makeCurrent()) {
      for (int i = 0; i < keys.length; i++) {
        ThreadContext.put(keys[i], "application-value");
        try {
          testing.runWithSpan("test", () -> LogManager.getLogger("TestLogger").info("with span"));
          LogManager.getLogger("TestLogger").info("without span");
        } finally {
          ThreadContext.clearAll();
        }
      }
    }

    assertThat(ListAppender.get().getEvents()).hasSize(6);
    for (int i = 0; i < keys.length; i++) {
      for (int eventIndex = 0; eventIndex < 2; eventIndex++) {
        Map<String, String> data =
            ListAppender.get().getEvents().get(i * 2 + eventIndex).getContextData();
        for (int keyIndex = 0; keyIndex < keys.length; keyIndex++) {
          if (keyIndex == i) {
            assertThat(data).containsEntry(keys[keyIndex], "application-value");
          } else {
            assertThat(data).doesNotContainKey(keys[keyIndex]);
          }
        }
        if (expectBaggage && i != 0) {
          assertThat(data).containsEntry("baggage.key", "value");
        } else {
          assertThat(data).doesNotContainKey("baggage.key");
        }
      }
    }
  }

  private CorrelationKeysTest() {}
}
