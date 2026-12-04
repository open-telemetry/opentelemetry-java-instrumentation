/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.micrometer.v1_5;

import static java.util.concurrent.TimeUnit.MILLISECONDS;

import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.TimeGauge;
import java.lang.ref.WeakReference;
import java.util.concurrent.atomic.AtomicLong;

public final class MicrometerTestApp {

  private static final AtomicLong VALUE = new AtomicLong(42);

  public static void registerGauge(String metricName) {
    MeterRegistry registry = Metrics.globalRegistry.getRegistries().iterator().next();
    Gauge.builder(metricName, VALUE, AtomicLong::doubleValue).register(registry);
  }

  public static void registerTimeGauge(String metricName) {
    MeterRegistry registry = Metrics.globalRegistry.getRegistries().iterator().next();
    TimeGauge.builder(metricName, VALUE, MILLISECONDS, AtomicLong::doubleValue).register(registry);
  }

  public static void registerGlobalGauge(String metricName) {
    // The global composite keeps its own strong reference to the gauge function.
    Gauge.builder(metricName, VALUE, AtomicLong::doubleValue).register(Metrics.globalRegistry);
  }

  public static void registerSupplierGauge(String metricName) {
    MeterRegistry registry = Metrics.globalRegistry.getRegistries().iterator().next();
    Gauge.builder(metricName, () -> VALUE.get()).register(registry);
  }

  public static void registerStrongGauge(String metricName) {
    MeterRegistry registry = Metrics.globalRegistry.getRegistries().iterator().next();
    Gauge.builder(metricName, VALUE, AtomicLong::doubleValue)
        .strongReference(true)
        .register(registry);
  }

  public static void registerStrongTimeGauge(String metricName)
      throws ReflectiveOperationException {
    MeterRegistry registry = Metrics.globalRegistry.getRegistries().iterator().next();
    TimeGauge.Builder<AtomicLong> builder =
        TimeGauge.builder(metricName, VALUE, MILLISECONDS, AtomicLong::doubleValue);
    // The compile-time Micrometer API does not expose TimeGauge strong references.
    TimeGauge.Builder.class.getMethod("strongReference", boolean.class).invoke(builder, true);
    builder.register(registry);
  }

  public static Object[] registerFunctionCounter(String metricName) {
    MeterRegistry registry = Metrics.globalRegistry.getRegistries().iterator().next();
    AtomicLong captured = new AtomicLong(42);
    FunctionCounter counter =
        FunctionCounter.builder(metricName, VALUE, ignored -> captured.get()).register(registry);
    return new Object[] {counter, new WeakReference<>(captured)};
  }

  public static Object remove(Object meter) {
    MeterRegistry registry = Metrics.globalRegistry.getRegistries().iterator().next();
    return registry.remove((Meter) meter);
  }

  private MicrometerTestApp() {}
}
