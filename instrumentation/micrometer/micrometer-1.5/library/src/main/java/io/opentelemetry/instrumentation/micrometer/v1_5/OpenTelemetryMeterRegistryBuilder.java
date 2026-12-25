/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.micrometer.v1_5;

import static java.util.concurrent.TimeUnit.SECONDS;

import com.google.errorprone.annotations.CanIgnoreReturnValue;
import io.micrometer.core.instrument.Clock;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.config.NamingConvention;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.metrics.MeterBuilder;
import io.opentelemetry.instrumentation.api.internal.EmbeddedInstrumentationProperties;
import io.opentelemetry.instrumentation.micrometer.v1_5.internal.Experimental;
import io.opentelemetry.instrumentation.micrometer.v1_5.internal.Internal;
import io.opentelemetry.instrumentation.micrometer.v1_5.internal.MetricCallbackRegistrar;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/** A builder of {@link OpenTelemetryMeterRegistry}. */
public final class OpenTelemetryMeterRegistryBuilder {

  // Visible for testing
  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.micrometer-1.5";

  static {
    Experimental.internalSetBaseTimeUnit(
        (builder, baseTimeUnit) -> builder.baseTimeUnit = baseTimeUnit);
    Experimental.internalSetPrometheusMode(
        (builder, prometheusMode) -> builder.prometheusMode = prometheusMode);
    Experimental.internalSetMicrometerHistogramGaugesEnabled(
        (builder, enabled) -> builder.histogramGaugesEnabled = enabled);
    Experimental.internalSetSuppressionPredicate(
        (builder, predicate) -> builder.suppressionPredicate = predicate);
    Internal.internalSetMetersHiddenFromSearch(
        (builder, hidden) -> builder.metersHiddenFromSearch = hidden);
    Internal.internalSetCloseDisabled((builder, disabled) -> builder.closeDisabled = disabled);
    Internal.internalSetMetricCallbackRegistrar(
        (builder, registrar) -> builder.metricCallbackRegistrar = registrar);
  }

  private final OpenTelemetry openTelemetry;
  private Clock clock = Clock.SYSTEM;
  private TimeUnit baseTimeUnit = SECONDS;
  private boolean prometheusMode = false;
  private boolean histogramGaugesEnabled = false;
  private boolean metersHiddenFromSearch = false;
  private Predicate<Meter.Id> suppressionPredicate = id -> false;
  private boolean closeDisabled = false;
  private MetricCallbackRegistrar metricCallbackRegistrar = MetricCallbackRegistrar.direct();

  OpenTelemetryMeterRegistryBuilder(OpenTelemetry openTelemetry) {
    this.openTelemetry = openTelemetry;
  }

  /** Sets a custom {@link Clock}. Useful for testing. */
  @CanIgnoreReturnValue
  public OpenTelemetryMeterRegistryBuilder setClock(Clock clock) {
    this.clock = clock;
    return this;
  }

  /**
   * Returns a new {@link OpenTelemetryMeterRegistry} with the settings of this {@link
   * OpenTelemetryMeterRegistryBuilder}.
   */
  public MeterRegistry build() {
    // prometheus mode overrides any unit settings with SECONDS
    TimeUnit baseTimeUnit = prometheusMode ? SECONDS : this.baseTimeUnit;
    NamingConvention namingConvention =
        prometheusMode ? PrometheusModeNamingConvention.INSTANCE : NamingConvention.identity;
    DistributionStatisticConfigModifier modifier =
        histogramGaugesEnabled
            ? DistributionStatisticConfigModifier.IDENTITY
            : DistributionStatisticConfigModifier.DISABLE_HISTOGRAM_GAUGES;

    MeterBuilder meterBuilder = openTelemetry.getMeterProvider().meterBuilder(INSTRUMENTATION_NAME);
    String version = EmbeddedInstrumentationProperties.findVersion(INSTRUMENTATION_NAME);
    if (version != null) {
      meterBuilder.setInstrumentationVersion(version);
    }
    return new OpenTelemetryMeterRegistry(
        clock,
        baseTimeUnit,
        namingConvention,
        modifier,
        metersHiddenFromSearch,
        suppressionPredicate,
        closeDisabled,
        metricCallbackRegistrar,
        meterBuilder.build());
  }
}
