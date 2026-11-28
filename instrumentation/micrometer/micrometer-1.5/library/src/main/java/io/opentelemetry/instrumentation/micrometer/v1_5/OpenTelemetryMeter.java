/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.micrometer.v1_5;

import static io.opentelemetry.instrumentation.micrometer.v1_5.Bridging.baseUnit;
import static io.opentelemetry.instrumentation.micrometer.v1_5.Bridging.tagsAsAttributes;
import static java.util.Collections.emptyList;

import io.micrometer.core.instrument.AbstractMeter;
import io.micrometer.core.instrument.Measurement;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.config.NamingConvention;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.metrics.DoubleCounterBuilder;
import io.opentelemetry.api.metrics.DoubleGaugeBuilder;
import io.opentelemetry.api.metrics.DoubleUpDownCounterBuilder;
import io.opentelemetry.instrumentation.micrometer.v1_5.internal.ObservableCallbackRegistrar;
import io.opentelemetry.instrumentation.micrometer.v1_5.internal.OpenTelemetryInstrument;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nullable;

final class OpenTelemetryMeter extends AbstractMeter
    implements Meter, RemovableMeter, OpenTelemetryInstrument {

  private final List<AutoCloseable> observableInstruments;

  // Micrometer's DefaultMeter stores measurements to return from measure().
  // This bridge doesn't support that read, but the meter still needs to keep the
  // measurements alive while registered because SDK callbacks hold them weakly.
  @SuppressWarnings("UnusedVariable")
  @Nullable
  private List<Measurement> measurements;

  private final AtomicBoolean removed = new AtomicBoolean();

  OpenTelemetryMeter(
      Id id,
      NamingConvention namingConvention,
      Iterable<Measurement> measurements,
      io.opentelemetry.api.metrics.Meter otelMeter,
      Bridging bridging,
      ObservableCallbackRegistrar callbackRegistrar) {
    super(id);
    Attributes attributes = tagsAsAttributes(id, namingConvention);

    List<AutoCloseable> observableInstruments = new ArrayList<>();
    List<Measurement> measurementReferences = new ArrayList<>();
    for (Measurement measurement : measurements) {
      measurementReferences.add(measurement);
      String name =
          bridging.statisticInstrumentName(id, measurement.getStatistic(), namingConvention);
      String description = bridging.description(name, id);
      String baseUnit = baseUnit(id);
      DoubleMeasurementRecorder<Measurement> callback =
          new DoubleMeasurementRecorder<>(measurement, Measurement::getValue, attributes);

      switch (measurement.getStatistic()) {
        case TOTAL:
        // fall through
        case TOTAL_TIME:
        case COUNT:
          DoubleCounterBuilder counterBuilder =
              otelMeter
                  .counterBuilder(name)
                  .ofDoubles()
                  .setDescription(description)
                  .setUnit(baseUnit);
          observableInstruments.add(
              callbackRegistrar.register(
                  callback, id.getClass(), counterBuilder::buildWithCallback));
          break;

        case ACTIVE_TASKS:
          DoubleUpDownCounterBuilder upDownCounterBuilder =
              otelMeter
                  .upDownCounterBuilder(name)
                  .ofDoubles()
                  .setDescription(description)
                  .setUnit(baseUnit);
          observableInstruments.add(
              callbackRegistrar.register(
                  callback, id.getClass(), upDownCounterBuilder::buildWithCallback));
          break;

        case DURATION:
        // fall through
        case MAX:
        case VALUE:
        case UNKNOWN:
          DoubleGaugeBuilder gaugeBuilder =
              otelMeter.gaugeBuilder(name).setDescription(description).setUnit(baseUnit);
          observableInstruments.add(
              callbackRegistrar.register(callback, id.getClass(), gaugeBuilder::buildWithCallback));
          break;
      }
    }
    this.observableInstruments = observableInstruments;
    this.measurements = measurementReferences;
  }

  @Override
  public Iterable<Measurement> measure() {
    UnsupportedReadLogger.logWarning();
    return emptyList();
  }

  @Override
  public void onRemove() {
    try {
      if (!removed.compareAndSet(false, true)) {
        return;
      }
      measurements = null;
      for (AutoCloseable observableInstrument : observableInstruments) {
        observableInstrument.close();
      }
    } catch (Exception e) {
      throw new IllegalStateException("SDK instruments should never throw on close()", e);
    }
  }
}
