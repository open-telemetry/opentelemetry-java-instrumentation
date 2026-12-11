/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.iceberg.v1_8;

import static java.util.Objects.requireNonNull;

import com.google.errorprone.annotations.CanIgnoreReturnValue;
import io.opentelemetry.api.OpenTelemetry;

/** A builder of {@link IcebergTelemetry}. */
public final class IcebergTelemetryBuilder {
  private final OpenTelemetry openTelemetry;
  private boolean emitExperimentalMetrics;

  IcebergTelemetryBuilder(OpenTelemetry openTelemetry) {
    this.openTelemetry = requireNonNull(openTelemetry, "openTelemetry");
  }

  /**
   * Sets whether to emit experimental Iceberg metrics and their attributes. Disabled by default.
   * These metrics and attributes may change or be removed in a future release.
   */
  @CanIgnoreReturnValue
  public IcebergTelemetryBuilder setEmitExperimentalMetrics(boolean emitExperimentalMetrics) {
    this.emitExperimentalMetrics = emitExperimentalMetrics;
    return this;
  }

  /** Returns a new {@link IcebergTelemetry} with the settings of this builder. */
  public IcebergTelemetry build() {
    return new IcebergTelemetry(openTelemetry, emitExperimentalMetrics);
  }
}
