/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.apachecommonspool.v2_0;

import io.opentelemetry.api.OpenTelemetry;
import org.apache.commons.pool2.impl.GenericKeyedObjectPoolMXBean;
import org.apache.commons.pool2.impl.GenericObjectPoolMXBean;

/** Entrypoint for instrumenting Apache Commons Pool 2 object pools. */
public final class CommonsPoolTelemetry {
  private final OpenTelemetry openTelemetry;
  private final boolean emitExperimentalMetrics;

  /** Returns a new {@link CommonsPoolTelemetry} configured with the given {@link OpenTelemetry}. */
  public static CommonsPoolTelemetry create(OpenTelemetry openTelemetry) {
    return builder(openTelemetry).build();
  }

  /** Returns a new {@link CommonsPoolTelemetryBuilder} configured with the given telemetry. */
  public static CommonsPoolTelemetryBuilder builder(OpenTelemetry openTelemetry) {
    return new CommonsPoolTelemetryBuilder(openTelemetry);
  }

  CommonsPoolTelemetry(OpenTelemetry openTelemetry, boolean emitExperimentalMetrics) {
    this.openTelemetry = openTelemetry;
    this.emitExperimentalMetrics = emitExperimentalMetrics;
  }

  /**
   * Start collecting metrics for the given generic object pool if experimental metrics are enabled.
   */
  public void registerMetrics(GenericObjectPoolMXBean pool, String poolName) {
    if (emitExperimentalMetrics) {
      CommonsPoolMetrics.registerMetrics(openTelemetry, pool, poolName);
    }
  }

  /**
   * Start collecting metrics for the given generic keyed object pool if experimental metrics are
   * enabled.
   */
  public void registerMetrics(GenericKeyedObjectPoolMXBean<?> pool, String poolName) {
    if (emitExperimentalMetrics) {
      CommonsPoolMetrics.registerMetrics(openTelemetry, pool, poolName);
    }
  }

  /** Stop collecting metrics for the given generic object pool. */
  public void unregisterMetrics(GenericObjectPoolMXBean pool) {
    if (emitExperimentalMetrics) {
      CommonsPoolMetrics.unregisterMetrics(pool);
    }
  }

  /** Stop collecting metrics for the given generic keyed object pool. */
  public void unregisterMetrics(GenericKeyedObjectPoolMXBean<?> pool) {
    if (emitExperimentalMetrics) {
      CommonsPoolMetrics.unregisterMetrics(pool);
    }
  }
}
