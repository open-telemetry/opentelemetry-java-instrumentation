/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awslambdacore.v1_0.internal;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.incubator.ExtendedOpenTelemetry;
import io.opentelemetry.api.incubator.config.DeclarativeConfigProperties;
import io.opentelemetry.common.ComponentLoader;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.autoconfigure.AutoConfiguredOpenTelemetrySdk;
import io.opentelemetry.sdk.autoconfigure.declarativeconfig.DeclarativeConfiguration;
import io.opentelemetry.sdk.autoconfigure.declarativeconfig.model.OpenTelemetryConfigurationModel;
import java.io.ByteArrayInputStream;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junitpioneer.jupiter.ClearEnvironmentVariable;
import org.junitpioneer.jupiter.SetEnvironmentVariable;

class WrapperConfigurationTest {

  @Test
  @SetEnvironmentVariable(key = WrapperConfiguration.OTEL_LAMBDA_FLUSH_TIMEOUT_ENV_KEY, value = "123")
  void instrumentationConfigurationTakesPrecedenceOverEnvironment() {
    String yaml =
        "file_format: 1.1\n"
            + "instrumentation/development:\n"
            + "  java:\n"
            + "    aws_lambda:\n"
            + "      flush_timeout: 456\n";
    OpenTelemetryConfigurationModel model =
        DeclarativeConfiguration.parse(new ByteArrayInputStream(yaml.getBytes(UTF_8)));

    try (OpenTelemetrySdk sdk =
        DeclarativeConfiguration.create(
                model, ComponentLoader.forClassLoader(getClass().getClassLoader()))
            .getSdk()) {
      assertThat(WrapperConfiguration.flushTimeout(sdk)).isEqualTo(Duration.ofMillis(456));
    }
  }

  @ParameterizedTest
  @CsvSource({"321, 321", "invalid, 10000", "'', 10000"})
  @ClearEnvironmentVariable(key = WrapperConfiguration.OTEL_LAMBDA_FLUSH_TIMEOUT_ENV_KEY)
  void autoConfiguredFlatProperties(String value, long expectedMillis) {
    Map<String, String> properties = new HashMap<>();
    properties.put("otel.traces.exporter", "none");
    properties.put("otel.metrics.exporter", "none");
    properties.put("otel.logs.exporter", "none");
    properties.put("otel.instrumentation.aws-lambda.flush-timeout", value);
    AutoConfiguredOpenTelemetrySdk autoConfiguredSdk =
        AutoConfiguredOpenTelemetrySdk.builder()
            .addPropertiesCustomizer(unused -> properties)
            .disableShutdownHook()
            .build();

    try (OpenTelemetrySdk ignored = autoConfiguredSdk.getOpenTelemetrySdk()) {
      assertThat(WrapperConfiguration.flushTimeout(autoConfiguredSdk))
          .isEqualTo(Duration.ofMillis(expectedMillis));
    }
  }

  @Test
  @SetEnvironmentVariable(key = WrapperConfiguration.OTEL_LAMBDA_FLUSH_TIMEOUT_ENV_KEY, value = "123")
  void environmentFallback() {
    ExtendedOpenTelemetry openTelemetry = mock(ExtendedOpenTelemetry.class);
    when(openTelemetry.getInstrumentationConfig("aws_lambda"))
        .thenReturn(DeclarativeConfigProperties.empty());

    assertThat(WrapperConfiguration.flushTimeout(openTelemetry)).isEqualTo(Duration.ofMillis(123));
    assertThat(WrapperConfiguration.flushTimeout(OpenTelemetry.noop()))
        .isEqualTo(Duration.ofMillis(123));
  }

  @Test
  @SetEnvironmentVariable(
      key = WrapperConfiguration.OTEL_LAMBDA_FLUSH_TIMEOUT_ENV_KEY,
      value = "invalid")
  void invalidEnvironmentUsesDefault() {
    assertThat(WrapperConfiguration.flushTimeout(OpenTelemetry.noop()))
        .isEqualTo(Duration.ofSeconds(10));
  }

  @Test
  @SetEnvironmentVariable(key = WrapperConfiguration.OTEL_LAMBDA_FLUSH_TIMEOUT_ENV_KEY, value = "")
  void emptyEnvironmentUsesDefault() {
    assertThat(WrapperConfiguration.flushTimeout(OpenTelemetry.noop()))
        .isEqualTo(Duration.ofSeconds(10));
  }

  @Test
  @ClearEnvironmentVariable(key = WrapperConfiguration.OTEL_LAMBDA_FLUSH_TIMEOUT_ENV_KEY)
  void defaultTimeout() {
    assertThat(WrapperConfiguration.flushTimeout(OpenTelemetry.noop()))
        .isEqualTo(Duration.ofSeconds(10));
  }
}
