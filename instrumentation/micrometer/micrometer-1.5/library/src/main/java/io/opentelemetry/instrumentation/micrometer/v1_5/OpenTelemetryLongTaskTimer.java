/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.micrometer.v1_5;

import static io.opentelemetry.instrumentation.micrometer.v1_5.Bridging.name;
import static io.opentelemetry.instrumentation.micrometer.v1_5.Bridging.tagsAsAttributes;
import static java.util.Collections.emptyList;

import io.micrometer.core.instrument.Clock;
import io.micrometer.core.instrument.Measurement;
import io.micrometer.core.instrument.config.NamingConvention;
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig;
import io.micrometer.core.instrument.internal.DefaultLongTaskTimer;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.metrics.Meter;
import io.opentelemetry.instrumentation.micrometer.v1_5.internal.OpenTelemetryInstrument;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

final class OpenTelemetryLongTaskTimer extends DefaultLongTaskTimer
    implements RemovableMeter, OpenTelemetryInstrument {

  private final DistributionStatisticConfig distributionStatisticConfig;
  private final CallbackRegistration<?> observableActiveTasks;
  private final CallbackRegistration<?> observableDuration;
  private final AtomicBoolean removed = new AtomicBoolean();

  OpenTelemetryLongTaskTimer(
      Id id,
      NamingConvention namingConvention,
      Clock clock,
      TimeUnit baseTimeUnit,
      DistributionStatisticConfig distributionStatisticConfig,
      Meter otelMeter,
      Bridging bridging) {
    super(id, clock, baseTimeUnit, distributionStatisticConfig, false);

    this.distributionStatisticConfig = distributionStatisticConfig;

    String name = name(id, namingConvention);
    Attributes attributes = tagsAsAttributes(id, namingConvention);

    this.observableActiveTasks =
        bridging.registerCallback(
            otelMeter
                    .upDownCounterBuilder(name + ".active")
                    .setDescription(bridging.description(name + ".active", id))
                    .setUnit("{tasks}")
                ::buildWithCallback,
            new LongMeasurementRecorder<>(this, DefaultLongTaskTimer::activeTasks, attributes));
    this.observableDuration =
        bridging.registerCallback(
            otelMeter
                    .upDownCounterBuilder(name + ".duration")
                    .ofDoubles()
                    .setDescription(bridging.description(name + ".duration", id))
                    .setUnit(TimeUnitHelper.getUnitString(baseTimeUnit))
                ::buildWithCallback,
            new DoubleMeasurementRecorder<>(this, t -> t.duration(t.baseTimeUnit()), attributes));
  }

  @Override
  public Iterable<Measurement> measure() {
    UnsupportedReadLogger.logWarning();
    return emptyList();
  }

  @Override
  public void onRemove() {
    if (!removed.compareAndSet(false, true)) {
      return;
    }
    RemovableMeter.close(observableActiveTasks);
    RemovableMeter.close(observableDuration);
  }

  boolean isUsingMicrometerHistograms() {
    return distributionStatisticConfig.isPublishingPercentiles()
        || distributionStatisticConfig.isPublishingHistogram();
  }
}
