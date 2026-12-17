/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.micrometer.v1_5;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.binder.jvm.JvmMemoryMetrics;
import io.micrometer.core.instrument.binder.jvm.JvmThreadMetrics;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.metrics.data.MetricData;
import org.assertj.core.api.AbstractIterableAssert;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

// Runs with experimental runtime telemetry metrics enabled, see build.gradle.kts.
class JvmMetricsDeduplicationExperimentalTest {
  private static final String MICROMETER_SCOPE = "io.opentelemetry.micrometer-1.5";
  private static final String RUNTIME_TELEMETRY_SCOPE = "io.opentelemetry.runtime-telemetry";

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void bufferMetricsAreReportedByRuntimeTelemetry() {
    new JvmMemoryMetrics().bindTo(Metrics.globalRegistry);
    new JvmThreadMetrics().bindTo(Metrics.globalRegistry);

    for (String name :
        new String[] {"jvm.buffer.count", "jvm.buffer.memory.used", "jvm.buffer.memory.limit"}) {
      testing.waitAndAssertMetrics(
          RUNTIME_TELEMETRY_SCOPE, name, AbstractIterableAssert::isNotEmpty);
    }
    // Complementary meters are still bridged; once one is exported, the bridge has been collected.
    testing.waitAndAssertMetrics(
        MICROMETER_SCOPE, "jvm.threads.peak", AbstractIterableAssert::isNotEmpty);

    assertThat(testing.metrics())
        .filteredOn(
            metric -> metric.getInstrumentationScopeInfo().getName().equals(MICROMETER_SCOPE))
        .extracting(MetricData::getName)
        .doesNotContain("jvm.buffer.count", "jvm.buffer.memory.used", "jvm.buffer.total.capacity");
  }
}
