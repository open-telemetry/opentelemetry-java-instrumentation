/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.dropwizardmetrics.v4_0;

import static org.assertj.core.api.Assertions.assertThat;

import com.codahale.metrics.Counter;
import com.codahale.metrics.MetricRegistry;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class DefaultEnablementTest {

  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.dropwizard-metrics-4.0";
  private static final boolean INSTRUMENTATION_ENABLED =
      Boolean.getBoolean("otel.instrumentation.dropwizard-metrics.enabled");

  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void defaultEnablement() {
    MetricRegistry registry = new MetricRegistry();
    Counter counter = registry.counter("default.enablement.counter");
    try {
      testing.runWithSpan("parent", () -> counter.inc());
      assertThat(counter.getCount()).isEqualTo(1);

      testing.waitAndAssertTraces(
          trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("parent")));

      if (INSTRUMENTATION_ENABLED) {
        testing.waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            metric ->
                metric
                    .hasName("default.enablement.counter")
                    .hasLongSumSatisfying(sum ->
                        sum.hasPointsSatisfying(point -> point.hasValue(1))));
      } else {
        assertThat(testing.metrics())
            .noneMatch(metric ->
                metric.getInstrumentationScopeInfo().getName().equals(INSTRUMENTATION_NAME));
      }
    } finally {
      registry.remove("default.enablement.counter");
    }
  }
}
