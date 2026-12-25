/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.micrometer.v1_5;

import static java.util.Collections.emptyList;

import io.micrometer.core.instrument.Clock;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.FunctionTimer;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.LongTaskTimer;
import io.micrometer.core.instrument.Measurement;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.TimeGauge;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.config.NamingConvention;
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig;
import io.micrometer.core.instrument.distribution.HistogramGauges;
import io.micrometer.core.instrument.distribution.pause.PauseDetector;
import io.micrometer.core.instrument.util.TimeUtils;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.micrometer.v1_5.internal.MetricCallbackRegistrar;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;
import java.util.function.ToLongFunction;
import javax.annotation.Nullable;

/**
 * A {@link MeterRegistry} implementation that forwards all the captured metrics to the {@linkplain
 * io.opentelemetry.api.metrics.Meter OpenTelemetry Meter} obtained from the passed {@link
 * OpenTelemetry} instance.
 *
 * <p>This bridge is not a general replacement for a read-capable Micrometer registry. Many reads
 * return {@code NaN}, zero, or empty measurements, though some reads are supported. Use a
 * read-capable registry alongside this bridge when Micrometer reads are needed.
 */
public final class OpenTelemetryMeterRegistry extends MeterRegistry {

  /**
   * Returns a new {@link OpenTelemetryMeterRegistry} configured with the given {@link
   * OpenTelemetry}.
   */
  public static MeterRegistry create(OpenTelemetry openTelemetry) {
    return builder(openTelemetry).build();
  }

  /**
   * Returns a new {@link OpenTelemetryMeterRegistryBuilder} configured with the given {@link
   * OpenTelemetry}.
   */
  public static OpenTelemetryMeterRegistryBuilder builder(OpenTelemetry openTelemetry) {
    return new OpenTelemetryMeterRegistryBuilder(openTelemetry);
  }

  private final Bridging bridging;
  private final TimeUnit baseTimeUnit;
  private final DistributionStatisticConfigModifier distributionStatisticConfigModifier;
  private final boolean metersHiddenFromSearch;
  private final Predicate<Meter.Id> suppressionPredicate;
  private final boolean closeDisabled;
  private final MetricCallbackRegistrar metricCallbackRegistrar;
  private final io.opentelemetry.api.metrics.Meter otelMeter;

  OpenTelemetryMeterRegistry(
      Clock clock,
      TimeUnit baseTimeUnit,
      NamingConvention namingConvention,
      DistributionStatisticConfigModifier distributionStatisticConfigModifier,
      boolean metersHiddenFromSearch,
      Predicate<Meter.Id> suppressionPredicate,
      boolean closeDisabled,
      MetricCallbackRegistrar metricCallbackRegistrar,
      io.opentelemetry.api.metrics.Meter otelMeter) {
    super(clock);
    this.bridging = new Bridging();
    this.baseTimeUnit = baseTimeUnit;
    this.distributionStatisticConfigModifier = distributionStatisticConfigModifier;
    this.metersHiddenFromSearch = metersHiddenFromSearch;
    this.suppressionPredicate = suppressionPredicate;
    this.closeDisabled = closeDisabled;
    this.metricCallbackRegistrar = metricCallbackRegistrar;
    this.otelMeter = otelMeter;

    this.config()
        .namingConvention(namingConvention)
        .onMeterRemoved(OpenTelemetryMeterRegistry::onMeterRemoved);
  }

  /**
   * Returns the registered meters, or an empty list when the meters are hidden from the search
   * APIs.
   *
   * <p>This registry only forwards metrics to OpenTelemetry and cannot read metric values back, so
   * hiding the meters lets readers that pick a single registry out of a {@link
   * io.micrometer.core.instrument.composite.CompositeMeterRegistry} skip this registry and read
   * from one that is able to report values.
   */
  @Override
  public List<Meter> getMeters() {
    return metersHiddenFromSearch ? emptyList() : super.getMeters();
  }

  @Override
  protected <T> Gauge newGauge(Meter.Id id, @Nullable T obj, ToDoubleFunction<T> valueFunction) {
    if (suppressionPredicate.test(id)) {
      return SuppressedInstruments.gauge(id);
    }
    return new OpenTelemetryGauge<>(
        id,
        config().namingConvention(),
        obj,
        valueFunction,
        otelMeter,
        bridging,
        metricCallbackRegistrar);
  }

  @Override
  protected <T> TimeGauge newTimeGauge(
      Meter.Id id, T obj, TimeUnit timeFunctionUnit, ToDoubleFunction<T> valueFunction) {
    TimeUnit baseTimeUnit = getBaseTimeUnit();
    Meter.Id idWithBaseUnit = id.withBaseUnit(baseTimeUnit.toString().toLowerCase(Locale.ROOT));
    ToDoubleFunction<T> convertedFunction =
        value ->
            TimeUtils.convert(valueFunction.applyAsDouble(value), timeFunctionUnit, baseTimeUnit);
    Gauge gauge = newGauge(idWithBaseUnit, obj, convertedFunction);
    return new OpenTelemetryTimeGauge(gauge, baseTimeUnit);
  }

  @Override
  protected Counter newCounter(Meter.Id id) {
    if (suppressionPredicate.test(id)) {
      return SuppressedInstruments.counter(id);
    }
    return new OpenTelemetryCounter(id, config().namingConvention(), otelMeter, bridging);
  }

  @Override
  protected LongTaskTimer newLongTaskTimer(
      Meter.Id id, DistributionStatisticConfig distributionStatisticConfig) {
    if (suppressionPredicate.test(id)) {
      return SuppressedInstruments.longTaskTimer(id);
    }
    OpenTelemetryLongTaskTimer timer =
        new OpenTelemetryLongTaskTimer(
            id,
            config().namingConvention(),
            clock,
            getBaseTimeUnit(),
            distributionStatisticConfig,
            otelMeter,
            bridging,
            metricCallbackRegistrar);
    if (timer.isUsingMicrometerHistograms()) {
      HistogramGauges.registerWithCommonFormat(timer, this);
    }
    return timer;
  }

  @Override
  protected Timer newTimer(
      Meter.Id id,
      DistributionStatisticConfig distributionStatisticConfig,
      PauseDetector pauseDetector) {
    if (suppressionPredicate.test(id)) {
      return SuppressedInstruments.timer(id);
    }
    OpenTelemetryTimer timer =
        new OpenTelemetryTimer(
            id,
            config().namingConvention(),
            clock,
            distributionStatisticConfig,
            distributionStatisticConfigModifier,
            pauseDetector,
            getBaseTimeUnit(),
            otelMeter,
            bridging);
    if (timer.isUsingMicrometerHistograms()) {
      HistogramGauges.registerWithCommonFormat(timer, this);
    }
    return timer;
  }

  @Override
  protected DistributionSummary newDistributionSummary(
      Meter.Id id, DistributionStatisticConfig distributionStatisticConfig, double scale) {
    if (suppressionPredicate.test(id)) {
      return SuppressedInstruments.distributionSummary(id);
    }
    OpenTelemetryDistributionSummary distributionSummary =
        new OpenTelemetryDistributionSummary(
            id,
            config().namingConvention(),
            clock,
            distributionStatisticConfig,
            distributionStatisticConfigModifier,
            scale,
            otelMeter,
            bridging);
    if (distributionSummary.isUsingMicrometerHistograms()) {
      HistogramGauges.registerWithCommonFormat(distributionSummary, this);
    }
    return distributionSummary;
  }

  @Override
  protected Meter newMeter(Meter.Id id, Meter.Type type, Iterable<Measurement> measurements) {
    if (suppressionPredicate.test(id)) {
      return SuppressedInstruments.meter(id);
    }
    return new OpenTelemetryMeter(
        id,
        config().namingConvention(),
        measurements,
        otelMeter,
        bridging,
        metricCallbackRegistrar);
  }

  @Override
  protected <T> FunctionTimer newFunctionTimer(
      Meter.Id id,
      T obj,
      ToLongFunction<T> countFunction,
      ToDoubleFunction<T> totalTimeFunction,
      TimeUnit totalTimeFunctionUnit) {
    if (suppressionPredicate.test(id)) {
      return SuppressedInstruments.functionTimer(id);
    }
    return new OpenTelemetryFunctionTimer<>(
        id,
        config().namingConvention(),
        obj,
        countFunction,
        totalTimeFunction,
        totalTimeFunctionUnit,
        getBaseTimeUnit(),
        otelMeter,
        bridging,
        metricCallbackRegistrar);
  }

  @Override
  protected <T> FunctionCounter newFunctionCounter(
      Meter.Id id, T obj, ToDoubleFunction<T> countFunction) {
    if (suppressionPredicate.test(id)) {
      return SuppressedInstruments.functionCounter(id);
    }
    return new OpenTelemetryFunctionCounter<>(
        id,
        config().namingConvention(),
        obj,
        countFunction,
        otelMeter,
        bridging,
        metricCallbackRegistrar);
  }

  @Override
  protected TimeUnit getBaseTimeUnit() {
    return baseTimeUnit;
  }

  @Override
  protected DistributionStatisticConfig defaultHistogramConfig() {
    return DistributionStatisticConfig.DEFAULT;
  }

  private static void onMeterRemoved(Meter meter) {
    if (meter instanceof RemovableMeter) {
      ((RemovableMeter) meter).onRemove();
    }
  }

  @Override
  public void close() {
    if (closeDisabled) {
      return;
    }
    try {
      super.close();
    } finally {
      // Unregister callbacks even for meters hidden from search.
      for (Meter meter : super.getMeters()) {
        onMeterRemoved(meter);
      }
    }
  }
}
