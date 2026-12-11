/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.iceberg.v1_8;

import io.opentelemetry.api.OpenTelemetry;
import org.apache.iceberg.Scan;
import org.apache.iceberg.ScanTask;
import org.apache.iceberg.ScanTaskGroup;

/** Entrypoint for instrumenting Apache Iceberg scan metrics */
public final class IcebergTelemetry {
  private final OpenTelemetry openTelemetry;
  private final boolean emitExperimentalMetrics;

  /** Returns a new {@link IcebergTelemetry} configured with the given {@link OpenTelemetry}. */
  public static IcebergTelemetry create(OpenTelemetry openTelemetry) {
    return builder(openTelemetry).build();
  }

  /** Returns a new {@link IcebergTelemetryBuilder} configured with the given telemetry. */
  public static IcebergTelemetryBuilder builder(OpenTelemetry openTelemetry) {
    return new IcebergTelemetryBuilder(openTelemetry);
  }

  IcebergTelemetry(OpenTelemetry openTelemetry, boolean emitExperimentalMetrics) {
    this.openTelemetry = openTelemetry;
    this.emitExperimentalMetrics = emitExperimentalMetrics;
  }

  /**
   * Returns an instrumented {@link Scan} that reports scan metrics using the configured {@link
   * OpenTelemetry} instance when experimental metrics are enabled.
   *
   * @param <T1> the child class, returned by method chaining, e.g., {@link
   *     Scan#project(org.apache.iceberg.Schema)}
   * @param <T2> the type of tasks produced by this scan
   * @param <T3> the type of task groups produced by this scan
   * @param scan the scan to instrument
   * @return an instrumented {@link Scan}
   */
  public <T1, T2 extends ScanTask, T3 extends ScanTaskGroup<T2>> T1 instrument(
      Scan<T1, T2, T3> scan) {
    if (!emitExperimentalMetrics) {
      // Use the fluent API to retain the scan's self type without collecting telemetry.
      return scan.metricsReporter(report -> {});
    }
    return scan.metricsReporter(new IcebergMetricsReporter(openTelemetry));
  }
}
