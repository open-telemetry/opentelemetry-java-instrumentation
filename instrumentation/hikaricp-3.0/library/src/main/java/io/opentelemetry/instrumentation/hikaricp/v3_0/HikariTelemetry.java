/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.hikaricp.v3_0;

import com.zaxxer.hikari.metrics.MetricsTrackerFactory;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.common.Attributes;
import javax.annotation.Nullable;

/** Entrypoint for instrumenting Hikari database connection pools. */
public final class HikariTelemetry {
  private final OpenTelemetry openTelemetry;

  /** Returns a new {@link HikariTelemetry} configured with the given {@link OpenTelemetry}. */
  public static HikariTelemetry create(OpenTelemetry openTelemetry) {
    return new HikariTelemetry(openTelemetry);
  }

  private HikariTelemetry(OpenTelemetry openTelemetry) {
    this.openTelemetry = openTelemetry;
  }

  /**
   * Returns a new {@link MetricsTrackerFactory} that can be registered using {@link
   * com.zaxxer.hikari.HikariConfig#setMetricsTrackerFactory(MetricsTrackerFactory)}.
   */
  public MetricsTrackerFactory createMetricsTrackerFactory() {
    return instrument(null, Attributes.empty());
  }

  /**
   * Returns an instrumented metrics tracker factory that delegates to the supplied factory, if
   * non-null. Register it using {@link
   * com.zaxxer.hikari.HikariConfig#setMetricsTrackerFactory(MetricsTrackerFactory)}.
   */
  public MetricsTrackerFactory instrument(@Nullable MetricsTrackerFactory delegate) {
    return instrument(delegate, Attributes.empty());
  }

  /**
   * Returns an instrumented metrics tracker factory with the supplied database attributes,
   * delegating to the supplied factory if non-null.
   */
  public MetricsTrackerFactory instrument(
      @Nullable MetricsTrackerFactory delegate, Attributes databaseAttributes) {
    return new OpenTelemetryMetricsTrackerFactory(openTelemetry, delegate, databaseAttributes);
  }
}
