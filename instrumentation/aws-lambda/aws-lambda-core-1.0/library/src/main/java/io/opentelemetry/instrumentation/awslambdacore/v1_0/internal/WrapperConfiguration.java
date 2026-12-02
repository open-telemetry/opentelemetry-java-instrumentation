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
    if (flatConfig != null) {
      DeclarativeConfigProperties config =
          DeclarativeConfigBridge.createInstrumentationConfig(flatConfig)
              .getInstrumentationConfig("aws_lambda");
      // The wrappers historically use the default for an invalid environment value.
      if (config.isLong("flush_timeout")) {
        return Duration.ofMillis(
            config.getLong("flush_timeout", OTEL_LAMBDA_FLUSH_TIMEOUT_DEFAULT.toMillis()));
      }
    }
    return flushTimeout(autoConfiguredSdk.getOpenTelemetrySdk());
  }

  public static Duration flushTimeout(OpenTelemetry openTelemetry) {
    Long configuredTimeout =
        DeclarativeConfigUtil.getInstrumentationConfig(openTelemetry, "aws_lambda")
            .getLong("flush_timeout");
    if (configuredTimeout != null) {
      return Duration.ofMillis(configuredTimeout);
    }
    // Preserve environment configuration for SDKs without an instrumentation config provider.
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
