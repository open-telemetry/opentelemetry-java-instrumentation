/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.micrometer.v1_5;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static java.util.Collections.singletonList;

import io.micrometer.core.instrument.Measurement;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Statistic;
import io.opentelemetry.instrumentation.test.utils.GcUtils;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.metrics.SdkMeterProvider;
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricReader;
import java.time.Duration;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class CustomMeterMeasurementTest {

  @Test
  void directlyRegisteredMeterReportsAfterGarbageCollection()
      throws InterruptedException, TimeoutException {
    InMemoryMetricReader reader = InMemoryMetricReader.create();

    try (SdkMeterProvider meterProvider =
        SdkMeterProvider.builder().registerMetricReader(reader).build()) {
      MeterRegistry registry =
          OpenTelemetryMeterRegistry.builder(
                  OpenTelemetrySdk.builder().setMeterProvider(meterProvider).build())
              .build();
      AtomicLong value = new AtomicLong(1);
      // Register directly so no composite registry retains the meter definition.
      Meter meter = registerCustomMeter(registry, value);

      try {
        GcUtils.awaitGc(Duration.ofSeconds(10));
        value.set(2);

        assertThat(reader.collectAllMetrics())
            .satisfiesExactly(metric ->
                assertThat(metric)
                    .hasName("custom.meter.value")
                    .hasDoubleGaugeSatisfying(
                        gauge -> gauge.hasPointsSatisfying(point -> point.hasValue(2))));
      } finally {
        registry.remove(meter);
        registry.close();
      }
    }
  }

  private static Meter registerCustomMeter(MeterRegistry registry, AtomicLong value) {
    return Meter.builder(
            "custom.meter",
            Meter.Type.OTHER,
            singletonList(new Measurement(value::doubleValue, Statistic.VALUE)))
        .register(registry);
  }
}
