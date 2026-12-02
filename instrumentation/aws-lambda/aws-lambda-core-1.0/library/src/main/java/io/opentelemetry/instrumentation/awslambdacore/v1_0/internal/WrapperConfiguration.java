/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awslambdacore.v1_0.internal;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.incubator.config.DeclarativeConfigProperties;
import io.opentelemetry.instrumentation.api.incubator.config.internal.DeclarativeConfigUtil;
import io.opentelemetry.instrumentation.config.bridge.DeclarativeConfigBridge;
import io.opentelemetry.sdk.autoconfigure.AutoConfiguredOpenTelemetrySdk;
import io.opentelemetry.sdk.autoconfigure.internal.AutoConfigureUtil;
import io.opentelemetry.sdk.autoconfigure.spi.ConfigProperties;
import io.opentelemetry.sdk.autoconfigure.spi.ConfigurationException;
import java.time.Duration;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class WrapperConfiguration {

  public static final String OTEL_LAMBDA_FLUSH_TIMEOUT_ENV_KEY =
      "OTEL_INSTRUMENTATION_AWS_LAMBDA_FLUSH_TIMEOUT";
  public static final Duration OTEL_LAMBDA_FLUSH_TIMEOUT_DEFAULT = Duration.ofSeconds(10);

  public static Duration flushTimeout(AutoConfiguredOpenTelemetrySdk autoConfiguredSdk) {
    ConfigProperties flatConfig = AutoConfigureUtil.getConfig(autoConfiguredSdk);
    if (flatConfig == null) {
      return flushTimeout(autoConfiguredSdk.getOpenTelemetrySdk());
    }
    return flushTimeout(
        DeclarativeConfigBridge.createInstrumentationConfig(flatConfig)
            .getInstrumentationConfig("aws_lambda"));
  }

  public static Duration flushTimeout(OpenTelemetry openTelemetry) {
    return flushTimeout(
        DeclarativeConfigUtil.getInstrumentationConfig(openTelemetry, "aws_lambda"));
  }

  private static Duration flushTimeout(DeclarativeConfigProperties config) {
    try {
      Long configuredTimeout = config.getLong("flush_timeout");
      if (configuredTimeout != null) {
        return Duration.ofMillis(configuredTimeout);
      }
    } catch (ConfigurationException ignored) {
      // An invalid value from the flat bridge must not prevent the environment fallback.
    }

    String lambdaFlushTimeout = System.getenv(OTEL_LAMBDA_FLUSH_TIMEOUT_ENV_KEY);
    if (lambdaFlushTimeout != null && !lambdaFlushTimeout.isEmpty()) {
      try {
        return Duration.ofMillis(Long.parseLong(lambdaFlushTimeout));
      } catch (NumberFormatException ignored) {
        // ignored - default used
      }
    }
    return OTEL_LAMBDA_FLUSH_TIMEOUT_DEFAULT;
  }

  private WrapperConfiguration() {}
}
