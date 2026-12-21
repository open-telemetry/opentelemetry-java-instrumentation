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
import io.opentelemetry.instrumentation.micrometer.v1_5.internal.OpenTelemetryInstrument;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

final class OpenTelemetryMeter extends AbstractMeter
    implements Meter, RemovableMeter, OpenTelemetryInstrument {

  private final List<CallbackRegistration<?>> observableInstruments;

  // Micrometer's DefaultMeter stores measurements to return from measure().
  // This bridge doesn't support that read, but the meter still needs to keep the
  // measurements alive while registered because SDK callbacks hold them weakly.
  private final List<Measurement> measurements = new ArrayList<>();

  private final AtomicBoolean removed = new AtomicBoolean();

  OpenTelemetryMeter(
      Id id,
      NamingConvention namingConvention,
      Iterable<Measurement> measurements,
      io.opentelemetry.api.metrics.Meter otelMeter,
      Bridging bridging) {
    super(id);
    Attributes attributes = tagsAsAttributes(id, namingConvention);

    List<CallbackRegistration<?>> observableInstruments = new ArrayList<>();
    for (Measurement measurement : measurements) {
      this.measurements.add(measurement);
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
          observableInstruments.add(
              bridging.registerCallback(
                  otelMeter
                          .counterBuilder(name)
                          .ofDoubles()
                          .setDescription(description)
                          .setUnit(baseUnit)
                      ::buildWithCallback,
                  callback));
          break;

        case ACTIVE_TASKS:
          observableInstruments.add(
              bridging.registerCallback(
                  otelMeter
                          .upDownCounterBuilder(name)
                          .ofDoubles()
                          .setDescription(description)
                          .setUnit(baseUnit)
                      ::buildWithCallback,
                  callback));
          break;

        case DURATION:
        // fall through
        case MAX:
        case VALUE:
        case UNKNOWN:
          observableInstruments.add(
              bridging.registerCallback(
                  otelMeter.gaugeBuilder(name).setDescription(description).setUnit(baseUnit)
                      ::buildWithCallback,
                  callback));
          break;
      }
    }
    this.observableInstruments = observableInstruments;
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
    measurements.clear();
    try {
      for (CallbackRegistration<?> observableInstrument : observableInstruments) {
        observableInstrument.close();
      }
    } catch (Exception e) {
      throw new IllegalStateException("SDK instruments should never throw on close()", e);
    }
  }
}
