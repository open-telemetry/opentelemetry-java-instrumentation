/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.apachecommonspool.v2_0;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.instrumentation.apachecommonspool.v2_0.CommonsPoolTelemetry;
import io.opentelemetry.instrumentation.api.incubator.config.internal.DeclarativeConfigUtil;

public class CommonsPoolSingletons {

  private static final boolean emitExperimentalMetrics =
      DeclarativeConfigUtil.getInstrumentationConfig(
              GlobalOpenTelemetry.get(), "apache_commons_pool")
          .getBoolean("emit_experimental_metrics/development", false);

  private static final CommonsPoolTelemetry telemetry =
      CommonsPoolTelemetry.create(GlobalOpenTelemetry.get());

  public static boolean emitExperimentalMetrics() {
    return emitExperimentalMetrics;
  }

  public static CommonsPoolTelemetry telemetry() {
    return telemetry;
  }

  private CommonsPoolSingletons() {}
}
