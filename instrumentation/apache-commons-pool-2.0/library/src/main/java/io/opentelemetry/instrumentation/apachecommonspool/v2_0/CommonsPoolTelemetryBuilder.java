/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.apachecommonspool.v2_0;

import static java.util.Objects.requireNonNull;

import com.google.errorprone.annotations.CanIgnoreReturnValue;
import io.opentelemetry.api.OpenTelemetry;

/** A builder of {@link CommonsPoolTelemetry}. */
public final class CommonsPoolTelemetryBuilder {
  private final OpenTelemetry openTelemetry;
  private boolean emitExperimentalMetrics;

  CommonsPoolTelemetryBuilder(OpenTelemetry openTelemetry) {
    this.openTelemetry = requireNonNull(openTelemetry, "openTelemetry");
  }

  /**
   * Sets whether to emit experimental Apache Commons Pool metrics and their attributes. Disabled by
   * default. These metrics and attributes may change or be removed in a future release.
   */
  @CanIgnoreReturnValue
  public CommonsPoolTelemetryBuilder setEmitExperimentalMetrics(boolean emitExperimentalMetrics) {
    this.emitExperimentalMetrics = emitExperimentalMetrics;
    return this;
  }

  /** Returns a new {@link CommonsPoolTelemetry} with the settings of this builder. */
  public CommonsPoolTelemetry build() {
    return new CommonsPoolTelemetry(openTelemetry, emitExperimentalMetrics);
  }
}
