/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.runtimetelemetry.internal;

import static java.util.Collections.emptySet;

import io.opentelemetry.api.metrics.Meter;
import java.io.Closeable;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import jdk.jfr.EventSettings;
import jdk.jfr.FlightRecorder;
import jdk.jfr.consumer.RecordingStream;

/**
 * Configuration holder for JFR telemetry. The multi-release JAR uses this implementation in place
 * of the base class on Java 17 and later.
 *
 * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
 * at any time.
 */
@SuppressWarnings("ClasspathShadowing")
public class JfrConfig {

  public static JfrConfig create() {
    return new JfrConfig();
  }

  private JfrConfig() {}

  public JfrTelemetry buildJfrTelemetry(
      Predicate<String> metricNamePredicate,
      Predicate<String> schemaMetricPredicate,
      Meter schemaMeter,
      Meter meterWithoutSchema,
      boolean requireCompleteJmxReplacement,
      boolean emitExperimentalJmxMetrics) {
    JfrRuntimeMetrics telemetry =
        JfrRuntimeMetrics.build(
            metricNamePredicate,
            schemaMetricPredicate,
            schemaMeter,
            meterWithoutSchema,
            requireCompleteJmxReplacement,
            emitExperimentalJmxMetrics);
    if (telemetry == null) {
      return new JfrTelemetry(null, emptySet());
    }
    return new JfrTelemetry(telemetry, telemetry.getMetricNames());
  }

  /**
   * JFR telemetry and the metric names it registered.
   *
   * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
   * at any time.
   */
  public static final class JfrTelemetry {
    @Nullable private final AutoCloseable telemetry;
    private final Set<String> metricNames;

    public JfrTelemetry(@Nullable AutoCloseable telemetry, Set<String> metricNames) {
      this.telemetry = telemetry;
      this.metricNames = Collections.unmodifiableSet(new HashSet<>(metricNames));
    }

    @Nullable
    public AutoCloseable getTelemetry() {
      return telemetry;
    }

    public Set<String> getMetricNames() {
      return metricNames;
    }
  }

  /**
   * This class is internal and is hence not for public use. Its APIs are unstable and can change at
   * any time.
   */
  // visible for testing
  public static class JfrRuntimeMetrics implements Closeable {
    private final List<RecordedEventHandler> recordedEventHandlers;
    private final Set<String> metricNames;
    private final RecordingStream recordingStream;
    private final CountDownLatch startUpLatch = new CountDownLatch(1);
    private volatile boolean closed = false;

    private JfrRuntimeMetrics(
        List<RecordedEventHandler> recordedEventHandlers, Set<String> metricNames) {
      this.recordedEventHandlers = recordedEventHandlers;
      this.metricNames = Collections.unmodifiableSet(new HashSet<>(metricNames));
      recordingStream = new RecordingStream();
      recordedEventHandlers.forEach(handler -> {
        EventSettings eventSettings = recordingStream.enable(handler.getEventName());
        handler.getPollingDuration().ifPresent(eventSettings::withPeriod);
        handler.getThreshold().ifPresent(eventSettings::withThreshold);
        recordingStream.onEvent(handler.getEventName(), handler);
      });
      recordingStream.onMetadata(event -> startUpLatch.countDown());
      Thread daemonRunner =
          new Thread(this::startRecordingStream, "OpenTelemetry JFR-Metrics-Runner");
      daemonRunner.setDaemon(true);
      daemonRunner.setContextClassLoader(null);
      daemonRunner.start();
    }

    private void startRecordingStream() {
      if (closed) {
        return;
      }

      try {
        recordingStream.start();
      } catch (IllegalStateException e) {
        // Can happen when close is called at the same time as start
        if (!closed) {
          throw e;
        }
      }
    }

    @Nullable
    static JfrRuntimeMetrics build(
        Predicate<String> metricNamePredicate,
        Predicate<String> schemaMetricPredicate,
        Meter schemaMeter,
        Meter meterWithoutSchema,
        boolean requireCompleteJmxReplacement,
        boolean emitExperimentalJmxMetrics) {
      if (!isJfrAvailable()) {
        return null;
      }
      List<RecordedEventHandler> handlers =
          HandlerRegistry.getHandlers(
              schemaMeter,
              metricNamePredicate.and(schemaMetricPredicate),
              requireCompleteJmxReplacement,
              emitExperimentalJmxMetrics);
      handlers.addAll(
          HandlerRegistry.getHandlers(
              meterWithoutSchema,
              metricNamePredicate.and(schemaMetricPredicate.negate()),
              requireCompleteJmxReplacement,
              emitExperimentalJmxMetrics));
      if (handlers.isEmpty()) {
        return null;
      }
      Set<String> metricNames = new HashSet<>();
      handlers.stream()
          .flatMap(handler -> handler.getMetricNames().stream())
          .forEach(metricNames::add);
      return new JfrRuntimeMetrics(handlers, metricNames);
    }

    @Override
    public void close() {
      closed = true;
      recordingStream.close();
      recordedEventHandlers.forEach(RecordedEventHandler::close);
    }

    // Visible for testing
    public List<RecordedEventHandler> getRecordedEventHandlers() {
      return recordedEventHandlers;
    }

    public Set<String> getMetricNames() {
      return metricNames;
    }

    // Visible for testing
    public RecordingStream getRecordingStream() {
      return recordingStream;
    }

    // Visible for testing
    public CountDownLatch getStartUpLatch() {
      return startUpLatch;
    }

    private static boolean isJfrAvailable() {
      try {
        return FlightRecorder.isAvailable();
      } catch (Throwable ignored) {
        // NoClassDefFoundError, UnsatisfiedLinkError (native images), or other issues
        return false;
      }
    }
  }
}
