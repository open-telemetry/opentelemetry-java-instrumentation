/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.micrometer.v1_5;

import static java.util.Collections.singletonList;
import static java.util.concurrent.TimeUnit.SECONDS;

import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.FunctionTimer;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.LongTaskTimer;
import io.micrometer.core.instrument.Measurement;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.Statistic;
import io.micrometer.core.instrument.TimeGauge;
import java.util.concurrent.atomic.AtomicLong;

// Loaded with Micrometer in an isolated application class loader.
public final class IsolatedMeterRegistrar {

  private static final AtomicLong value = new AtomicLong();

  public static Runnable register() {
    Gauge.builder("isolated.gauge", value, v -> v.doubleValue()).register(Metrics.globalRegistry);
    TimeGauge.builder("isolated.time", value, SECONDS, v -> v.doubleValue())
        .register(Metrics.globalRegistry);
    FunctionCounter.builder("isolated.counter", value, v -> v.doubleValue())
        .register(Metrics.globalRegistry);
    FunctionTimer.builder(
            "isolated.timer", value, v -> v.longValue(), v -> v.doubleValue(), SECONDS)
        .register(Metrics.globalRegistry);
    LongTaskTimer longTaskTimer =
        LongTaskTimer.builder("isolated.long_task").register(Metrics.globalRegistry);
    Meter.builder(
            "isolated.custom",
            Meter.Type.OTHER,
            singletonList(new Measurement(() -> value.doubleValue(), Statistic.VALUE)))
        .register(Metrics.globalRegistry);
    return () -> {
      value.set(42);
      longTaskTimer.start();
    };
  }

  private IsolatedMeterRegistrar() {}
}
