/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.micrometer.v1_5;

import static java.util.Collections.emptyList;

import io.micrometer.core.instrument.AbstractMeter;
import io.micrometer.core.instrument.FunctionTimer;
import io.micrometer.core.instrument.Measurement;
import io.micrometer.core.instrument.config.NamingConvention;
import io.micrometer.core.instrument.util.TimeUtils;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.metrics.DoubleCounterBuilder;
import io.opentelemetry.api.metrics.LongCounterBuilder;
import io.opentelemetry.api.metrics.Meter;
import io.opentelemetry.instrumentation.micrometer.v1_5.internal.MetricCallbackRegistrar;
import io.opentelemetry.instrumentation.micrometer.v1_5.internal.OpenTelemetryInstrument;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.ToDoubleFunction;
import java.util.function.ToLongFunction;

final class OpenTelemetryFunctionTimer<T> extends AbstractMeter
    implements FunctionTimer, RemovableMeter, OpenTelemetryInstrument {
  private final TimeUnit baseTimeUnit;
  private final AutoCloseable countRegistration;
  private final AutoCloseable totalTimeRegistration;
  private final AtomicBoolean removed = new AtomicBoolean();

  OpenTelemetryFunctionTimer(
      Id id,
      NamingConvention namingConvention,
      T obj,
      ToLongFunction<T> countFunction,
      ToDoubleFunction<T> totalTimeFunction,
      TimeUnit totalTimeFunctionUnit,
      TimeUnit baseTimeUnit,
      Meter otelMeter,
      Bridging bridging,
      MetricCallbackRegistrar callbackRegistrar) {
    super(id);
    this.baseTimeUnit = baseTimeUnit;

    String name = Bridging.name(id, namingConvention);
    Attributes attributes = Bridging.tagsAsAttributes(id, namingConvention);

    LongCounterBuilder countBuilder =
        otelMeter
            .counterBuilder(name + ".count")
            .setDescription(bridging.description(name + ".count", id))
            .setUnit("{invocation}");
    countRegistration =
        callbackRegistrar.register(
            new LongMeasurementRecorder<>(obj, countFunction, attributes),
            id.getClass(),
            countFunction.getClass(),
            countBuilder::buildWithCallback);

    DoubleCounterBuilder totalTimeBuilder =
        otelMeter
            .counterBuilder(name + ".sum")
            .ofDoubles()
            .setDescription(bridging.description(name + ".sum", id))
            .setUnit(TimeUnitHelper.getUnitString(baseTimeUnit));
    totalTimeRegistration =
        callbackRegistrar.register(
            new DoubleMeasurementRecorder<>(
                obj,
                val ->
                    TimeUtils.convert(
                        totalTimeFunction.applyAsDouble(val), totalTimeFunctionUnit, baseTimeUnit),
                attributes),
            id.getClass(),
            totalTimeFunction.getClass(),
            totalTimeBuilder::buildWithCallback);
  }

  @Override
  public double count() {
    UnsupportedReadLogger.logWarning();
    return Double.NaN;
  }

  @Override
  public double totalTime(TimeUnit unit) {
    UnsupportedReadLogger.logWarning();
    return Double.NaN;
  }

  @Override
  public double mean(TimeUnit unit) {
    UnsupportedReadLogger.logWarning();
    return Double.NaN;
  }

  @Override
  public TimeUnit baseTimeUnit() {
    return baseTimeUnit;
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
    RemovableMeter.close(countRegistration);
    RemovableMeter.close(totalTimeRegistration);
  }
}
