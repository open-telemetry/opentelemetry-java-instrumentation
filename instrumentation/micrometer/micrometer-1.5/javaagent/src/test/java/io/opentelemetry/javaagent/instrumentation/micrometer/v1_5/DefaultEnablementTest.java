/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.micrometer.v1_5;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Metrics;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class DefaultEnablementTest {

  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.micrometer-1.5";
  private static final boolean EXPECT_TELEMETRY =
      !Boolean.getBoolean("test.expectInstrumentationDisabled");

  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void defaultEnablement() {
    Counter counter = Metrics.counter("default.enablement.counter");
    try {
      counter.increment();

      if (EXPECT_TELEMETRY) {
        testing.waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            metric ->
                metric
                    .hasName("default.enablement.counter")
                    .hasDoubleSumSatisfying(
                        sum -> sum.hasPointsSatisfying(point -> point.hasValue(1))));
      } else {
        assertThat(testing.metrics())
            .noneMatch(metric ->
                metric.getInstrumentationScopeInfo().getName().equals(INSTRUMENTATION_NAME));
      }
    } finally {
      Metrics.globalRegistry.remove(counter);
    }
  }
}
