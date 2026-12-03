/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.micrometer.v1_5;

import static io.opentelemetry.instrumentation.micrometer.v1_5.AbstractCounterTest.INSTRUMENTATION_NAME;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static java.util.concurrent.TimeUnit.MILLISECONDS;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.TimeGauge;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class GaugeTest extends AbstractGaugeTest {

  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @RegisterExtension
  static final MicrometerTestingExtension micrometerExtension =
      new MicrometerTestingExtension(testing);

  @Override
  protected InstrumentationExtension testing() {
    return testing;
  }

  @Test
  void removeTimeGaugeUnregistersCallback() {
    MeterRegistry registry = OpenTelemetryMeterRegistry.builder(testing.getOpenTelemetry()).build();
    try {
      AtomicLong value = new AtomicLong(42);
      TimeGauge gauge =
          TimeGauge.builder("test.time.remove", value, MILLISECONDS, AtomicLong::doubleValue)
              .register(registry);

      testing.waitAndAssertMetrics(
          INSTRUMENTATION_NAME,
          metric ->
              metric
                  .hasName("test.time.remove")
                  .hasDoubleGaugeSatisfying(
                      data -> data.hasPointsSatisfying(point -> point.hasValue(0.042))));

      testing.clearData();
      registry.remove(gauge);
      assertThat(testing.metrics())
          .noneMatch(metric ->
              metric.getInstrumentationScopeInfo().getName().equals(INSTRUMENTATION_NAME)
                  && metric.getName().equals("test.time.remove"));
    } finally {
      registry.close();
    }
  }
}
