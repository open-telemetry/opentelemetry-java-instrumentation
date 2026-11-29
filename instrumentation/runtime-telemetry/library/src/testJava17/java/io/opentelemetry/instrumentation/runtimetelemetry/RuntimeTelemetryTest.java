/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.runtimetelemetry;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static java.util.Collections.singletonList;

import io.github.netmikey.logunit.api.LogCapturer;
import io.opentelemetry.instrumentation.api.config.IncludeExclude;
import io.opentelemetry.instrumentation.runtimetelemetry.internal.Experimental;
import io.opentelemetry.instrumentation.runtimetelemetry.internal.JfrConfig;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.metrics.SdkMeterProvider;
import io.opentelemetry.sdk.metrics.data.MetricData;
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricReader;
import java.util.concurrent.atomic.AtomicBoolean;
import jdk.jfr.FlightRecorder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class RuntimeTelemetryTest {

  @RegisterExtension
  final LogCapturer logs = LogCapturer.create().captureForType(RuntimeTelemetry.class);

  @RegisterExtension final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  private InMemoryMetricReader reader;
  private OpenTelemetrySdk sdk;

  @BeforeEach
  void setup() {
    try {
      Class.forName("jdk.jfr.FlightRecorder");
    } catch (ClassNotFoundException ignored) {
      Assumptions.abort("JFR not present");
    }
    Assumptions.assumeTrue(FlightRecorder.isAvailable(), "JFR not available");

    reader = InMemoryMetricReader.create();
    sdk =
        OpenTelemetrySdk.builder()
            .setMeterProvider(SdkMeterProvider.builder().registerMetricReader(reader).build())
            .build();
  }

  @AfterEach
  void tearDown() {
    if (sdk != null) {
      sdk.getSdkMeterProvider().close();
    }
  }

  @Test
  void create_Default() {
    RuntimeTelemetry runtimeTelemetry = RuntimeTelemetry.create(sdk);
    cleanup.deferCleanup(runtimeTelemetry);

    assertThat(reader.collectAllMetrics())
        .isNotEmpty()
        .allSatisfy(metric -> {
          assertThat(metric.getInstrumentationScopeInfo().getName())
              .isEqualTo("io.opentelemetry.runtime-telemetry");
        });
  }

  @Test
  void builder_DefaultNoJfr() {
    // By default, no JFR features are enabled because all features either overlap
    // with JMX or are experimental
    var runtimeTelemetry = RuntimeTelemetry.builder(sdk).build();
    cleanup.deferCleanup(runtimeTelemetry);

    assertThat(runtimeTelemetry.getJfrTelemetry()).isNull();
  }

  @Test
  void builder_WithFeatureEnabled() {
    RuntimeTelemetryBuilder builder = RuntimeTelemetry.builder(sdk);
    Experimental.setJfrMetrics(
        builder, IncludeExclude.builder().setIncluded(singletonList("jvm.cpu.longlock")).build());
    var runtimeTelemetry = builder.build();
    cleanup.deferCleanup(runtimeTelemetry);

    JfrConfig.JfrRuntimeMetrics jfrRuntimeMetrics =
        (JfrConfig.JfrRuntimeMetrics) runtimeTelemetry.getJfrTelemetry();
    assertThat(jfrRuntimeMetrics).isNotNull();
    assertThat(jfrRuntimeMetrics.getRecordedEventHandlers())
        .hasSizeGreaterThan(0)
        .allSatisfy(handler -> {
          assertThat(handler.getMetricNames()).contains("jvm.cpu.longlock");
        });
  }

  @Test
  void close() throws InterruptedException {
    RuntimeTelemetryBuilder builder = RuntimeTelemetry.builder(sdk);
    Experimental.setJfrMetrics(
        builder, IncludeExclude.builder().setIncluded(singletonList("jvm.thread.count")).build());
    try (RuntimeTelemetry jfrTelemetry = builder.build()) {
      JfrConfig.JfrRuntimeMetrics jfrRuntimeMetrics =
          (JfrConfig.JfrRuntimeMetrics) jfrTelemetry.getJfrTelemetry();

      // Track whether RecordingStream has been closed
      AtomicBoolean recordingStreamClosed = new AtomicBoolean(false);
      jfrRuntimeMetrics.getRecordingStream().onClose(() -> recordingStreamClosed.set(true));

      assertThat(reader.collectAllMetrics())
          .extracting(MetricData::getName)
          .contains("jvm.thread.count", "jvm.cpu.count");

      jfrTelemetry.close();
      logs.assertDoesNotContain("RuntimeTelemetry is already closed");
      assertThat(recordingStreamClosed.get()).isTrue();

      jfrRuntimeMetrics.getRecordingStream().awaitTermination();

      // The GC histogram can retain measurements recorded before the listener was removed.
      assertThat(reader.collectAllMetrics())
          .filteredOn(metric -> !metric.getName().equals("jvm.gc.duration"))
          .isEmpty();

      jfrTelemetry.close();
      logs.assertContains("RuntimeTelemetry is already closed");
    }
  }
}
