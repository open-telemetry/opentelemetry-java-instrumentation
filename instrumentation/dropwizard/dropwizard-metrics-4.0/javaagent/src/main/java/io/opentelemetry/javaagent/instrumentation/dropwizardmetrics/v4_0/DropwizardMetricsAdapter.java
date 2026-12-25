/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.dropwizardmetrics.v4_0;

import static java.util.logging.Level.WARNING;

import com.codahale.metrics.Counter;
import com.codahale.metrics.Gauge;
import com.codahale.metrics.Histogram;
import com.codahale.metrics.Meter;
import com.codahale.metrics.MetricRegistry;
import com.codahale.metrics.MetricRegistryListener;
import com.codahale.metrics.Timer;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.metrics.DoubleHistogram;
import io.opentelemetry.api.metrics.LongCounter;
import io.opentelemetry.api.metrics.LongHistogram;
import io.opentelemetry.api.metrics.LongUpDownCounter;
import io.opentelemetry.api.metrics.MeterBuilder;
import io.opentelemetry.api.metrics.ObservableDoubleGauge;
import io.opentelemetry.api.metrics.ObservableDoubleMeasurement;
import io.opentelemetry.instrumentation.api.internal.EmbeddedInstrumentationProperties;
import io.opentelemetry.javaagent.bootstrap.WeakRefConsumer;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Consumer;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import javax.annotation.Nullable;

public class DropwizardMetricsAdapter implements MetricRegistryListener {

  private static final Logger logger = Logger.getLogger(DropwizardMetricsAdapter.class.getName());

  private static final Pattern INVALID_CHARACTERS = Pattern.compile("[^a-zA-Z0-9._/-]");

  private final io.opentelemetry.api.metrics.Meter otelMeter;
  private final MetricRegistry registry;

  private final Map<String, DoubleHistogram> otelDoubleHistograms = new ConcurrentHashMap<>();
  private final Map<String, LongCounter> otelCounters = new ConcurrentHashMap<>();
  private final Map<String, LongHistogram> otelHistograms = new ConcurrentHashMap<>();
  private final Map<String, LongUpDownCounter> otelUpDownCounters = new ConcurrentHashMap<>();
  private final ConcurrentMap<String, GaugeRegistration> gaugeRegistrations =
      new ConcurrentHashMap<>();

  private final Map<String, Counter> dropwizardCounters = new ConcurrentHashMap<>();
  private final Map<String, Histogram> dropwizardHistograms = new ConcurrentHashMap<>();
  private final Map<String, Meter> dropwizardMeters = new ConcurrentHashMap<>();
  private final Map<String, Timer> dropwizardTimers = new ConcurrentHashMap<>();

  public DropwizardMetricsAdapter(OpenTelemetry openTelemetry, MetricRegistry registry) {
    this.registry = registry;
    String instrumentationName = "io.opentelemetry.dropwizard-metrics-4.0";
    MeterBuilder meterBuilder = openTelemetry.getMeterProvider().meterBuilder(instrumentationName);
    String version = EmbeddedInstrumentationProperties.findVersion(instrumentationName);
    if (version != null) {
      meterBuilder.setInstrumentationVersion(version);
    }
    this.otelMeter = meterBuilder.build();
  }

  /**
   * Sanitizes instrument names to comply with OpenTelemetry specification. Instrument names must
   * consist of alphanumeric characters, '_', '.', '-', '/', and must start with a letter. Invalid
   * characters are stripped from the name. Logs a warning if the name is changed or if the name is
   * invalid and cannot be sanitized.
   *
   * @param name the original metric name from Dropwizard
   * @return the sanitized instrument name, or null if invalid (causing instrument creation to be
   *     skipped)
   */
  @Nullable
  private static String sanitizeInstrumentName(String name) {
    if (name.isEmpty()) {
      logger.log(WARNING, "Dropwizard metric name is empty, skipping instrument creation");
      return null;
    }

    // Strip all characters that are not alphanumeric, '_', '.', '-', or '/'
    String sanitized = INVALID_CHARACTERS.matcher(name).replaceAll("");

    if (sanitized.isEmpty()) {
      logger.log(
          WARNING,
          "Dropwizard metric name ''{0}'' contains no valid characters after sanitization, skipping instrument creation",
          name);
      return null;
    }

    // Ensure the name starts with a letter
    if (!Character.isLetter(sanitized.charAt(0))) {
      logger.log(
          WARNING,
          "Dropwizard metric name ''{0}'' does not start with a letter after sanitization, skipping instrument creation",
          name);
      return null;
    }

    // Ensure max length of 255 characters (OpenTelemetry specification limit)
    if (sanitized.length() > 255) {
      logger.log(
          WARNING,
          "Dropwizard metric name ''{0}'' exceeds 255 character limit, truncating to ''{1}''",
          new Object[] {name, sanitized.substring(0, 255)});
      sanitized = sanitized.substring(0, 255);
    }

    // Log if sanitization changed the name
    if (!sanitized.equals(name)) {
      logger.log(
          WARNING,
          "Dropwizard metric name ''{0}'' has been sanitized to ''{1}''",
          new Object[] {name, sanitized});
    }

    return sanitized;
  }

  @Override
  public void onGaugeAdded(String name, Gauge<?> gauge) {
    String sanitizedName = sanitizeInstrumentName(name);
    if (sanitizedName == null) {
      return;
    }
    GaugeCallback callback = new GaugeCallback(gauge);
    GaugeRegistration pending = new GaugeRegistration(callback, null);
    ObservableDoubleGauge handle = null;
    boolean registered = false;
    try {
      if (!publishIfCurrent(name, pending)) {
        return;
      }
      WeakRefConsumer<ObservableDoubleMeasurement> weakCallback =
          new WeakRefConsumer<>(new WeakReference<>(callback));
      handle = otelMeter.gaugeBuilder(sanitizedName).buildWithCallback(weakCallback);
      weakCallback.closeWhenCollected(handle);
      registered =
          gaugeRegistrations.replace(name, pending, new GaugeRegistration(callback, handle));
    } finally {
      if (!registered) {
        gaugeRegistrations.remove(name, pending);
        if (handle != null) {
          handle.close();
        }
      }
    }
  }

  private boolean publishIfCurrent(String name, GaugeRegistration registration) {
    GaugeRegistration previous;
    boolean published;
    // Read the holder before checking the native gauge so a delayed add cannot overwrite a
    // registration published between the check and the update.
    do {
      previous = gaugeRegistrations.get(name);
      if (registry.getMetrics().get(name) != registration.callback.dropwizardGauge) {
        return false;
      }
      published =
          previous == null
              ? gaugeRegistrations.putIfAbsent(name, registration) == null
              : gaugeRegistrations.replace(name, previous, registration);
    } while (!published);

    if (previous != null) {
      previous.close();
    }
    // Removal may have completed before we published the registration.
    return registry.getMetrics().get(name) == registration.callback.dropwizardGauge;
  }

  @Override
  public void onGaugeRemoved(String name) {
    GaugeRegistration registration = gaugeRegistrations.get(name);
    // A removal notification carries only the name and may refer to an older gauge.
    if (registration == null
        || registry.getMetrics().get(name) == registration.callback.dropwizardGauge) {
      return;
    }
    if (gaugeRegistrations.remove(name, registration)) {
      registration.close();
      return;
    }
    // The only transition for the same callback is from pending to completed.
    GaugeRegistration current = gaugeRegistrations.get(name);
    if (current != null
        && current.callback == registration.callback
        && gaugeRegistrations.remove(name, current)) {
      current.close();
    }
  }

  @Override
  public void onCounterAdded(String name, Counter dropwizardCounter) {
    String sanitizedName = sanitizeInstrumentName(name);
    if (sanitizedName == null) {
      return;
    }
    dropwizardCounters.put(name, dropwizardCounter);
    LongUpDownCounter otelCounter =
        otelUpDownCounters.computeIfAbsent(
            name, n -> otelMeter.upDownCounterBuilder(sanitizedName).build());
    DropwizardMetricsRecorder.bindCounter(dropwizardCounter, otelCounter);
  }

  @Override
  public void onCounterRemoved(String name) {
    Counter dropwizardCounter = dropwizardCounters.remove(name);
    otelUpDownCounters.remove(name);
    if (dropwizardCounter != null) {
      DropwizardMetricsRecorder.unbindCounter(dropwizardCounter);
    }
  }

  @Override
  public void onHistogramAdded(String name, Histogram dropwizardHistogram) {
    String sanitizedName = sanitizeInstrumentName(name);
    if (sanitizedName == null) {
      return;
    }
    dropwizardHistograms.put(name, dropwizardHistogram);
    LongHistogram otelHistogram =
        otelHistograms.computeIfAbsent(
            name, n -> otelMeter.histogramBuilder(sanitizedName).ofLongs().build());
    DropwizardMetricsRecorder.bindHistogram(dropwizardHistogram, otelHistogram);
  }

  @Override
  public void onHistogramRemoved(String name) {
    Histogram dropwizardHistogram = dropwizardHistograms.remove(name);
    otelHistograms.remove(name);
    if (dropwizardHistogram != null) {
      DropwizardMetricsRecorder.unbindHistogram(dropwizardHistogram);
    }
  }

  @Override
  public void onMeterAdded(String name, Meter dropwizardMeter) {
    String sanitizedName = sanitizeInstrumentName(name);
    if (sanitizedName == null) {
      return;
    }
    dropwizardMeters.put(name, dropwizardMeter);
    LongCounter otelCounter =
        otelCounters.computeIfAbsent(name, n -> otelMeter.counterBuilder(sanitizedName).build());
    DropwizardMetricsRecorder.bindMeter(dropwizardMeter, otelCounter);
  }

  @Override
  public void onMeterRemoved(String name) {
    Meter dropwizardMeter = dropwizardMeters.remove(name);
    otelCounters.remove(name);
    if (dropwizardMeter != null) {
      DropwizardMetricsRecorder.unbindMeter(dropwizardMeter);
    }
  }

  @Override
  public void onTimerAdded(String name, Timer dropwizardTimer) {
    String sanitizedName = sanitizeInstrumentName(name);
    if (sanitizedName == null) {
      return;
    }
    dropwizardTimers.put(name, dropwizardTimer);
    DoubleHistogram otelHistogram =
        otelDoubleHistograms.computeIfAbsent(
            name, n -> otelMeter.histogramBuilder(sanitizedName).setUnit("ms").build());
    DropwizardMetricsRecorder.bindTimer(dropwizardTimer, otelHistogram);
  }

  @Override
  public void onTimerRemoved(String name) {
    Timer dropwizardTimer = dropwizardTimers.remove(name);
    otelDoubleHistograms.remove(name);
    if (dropwizardTimer != null) {
      DropwizardMetricsRecorder.unbindTimer(dropwizardTimer);
    }
  }

  private static final class GaugeRegistration {

    private final GaugeCallback callback;
    @Nullable private final ObservableDoubleGauge handle;

    private GaugeRegistration(GaugeCallback callback, @Nullable ObservableDoubleGauge handle) {
      this.callback = callback;
      this.handle = handle;
    }

    private void close() {
      if (handle != null) {
        handle.close();
      }
    }
  }

  private static final class GaugeCallback implements Consumer<ObservableDoubleMeasurement> {

    private final Gauge<?> dropwizardGauge;

    private GaugeCallback(Gauge<?> dropwizardGauge) {
      this.dropwizardGauge = dropwizardGauge;
    }

    @Override
    public void accept(ObservableDoubleMeasurement measurement) {
      Object value = dropwizardGauge.getValue();
      if (value instanceof Number) {
        measurement.record(((Number) value).doubleValue());
      }
    }
  }
}
