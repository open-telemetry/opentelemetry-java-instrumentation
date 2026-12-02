/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awslambdacore.v1_0.internal;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.autoconfigure.AutoConfiguredOpenTelemetrySdk;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junitpioneer.jupiter.ClearEnvironmentVariable;
import org.junitpioneer.jupiter.SetEnvironmentVariable;
import uk.org.webcompere.systemstubs.jupiter.SystemStub;
import uk.org.webcompere.systemstubs.jupiter.SystemStubsExtension;
import uk.org.webcompere.systemstubs.properties.SystemProperties;

@ExtendWith(SystemStubsExtension.class)
class WrapperConfigurationTest {

  @SystemStub private SystemProperties systemProperties;

  @ParameterizedTest
  @CsvSource({"456, 456", ", 123"})
  @SetEnvironmentVariable(
      key = WrapperConfiguration.OTEL_LAMBDA_FLUSH_TIMEOUT_ENV_KEY,
      value = "123")
  void autoConfiguredYaml(@Nullable String value, long expectedMillis, @TempDir Path tempDir)
      throws IOException {
    String yaml = "file_format: 1.1\n";
    if (value != null) {
      yaml +=
          "instrumentation/development:\n"
              + "  java:\n"
              + "    aws_lambda:\n"
              + "      flush_timeout: "
              + value
              + "\n";
    }
    Path configFile = Files.write(tempDir.resolve("otel.yaml"), yaml.getBytes(UTF_8));
    systemProperties.set("otel.config.file", configFile.toString());

    AutoConfiguredOpenTelemetrySdk autoConfiguredSdk =
        AutoConfiguredOpenTelemetrySdk.builder().disableShutdownHook().build();
    try (OpenTelemetrySdk ignored = autoConfiguredSdk.getOpenTelemetrySdk()) {
      assertThat(WrapperConfiguration.flushTimeout(autoConfiguredSdk))
          .isEqualTo(Duration.ofMillis(expectedMillis));
    }
  }

  @ParameterizedTest
  @CsvSource({"321, 321", "invalid, 123", "'', 123"})
  @SetEnvironmentVariable(
      key = WrapperConfiguration.OTEL_LAMBDA_FLUSH_TIMEOUT_ENV_KEY,
      value = "123")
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
  @SetEnvironmentVariable(
      key = WrapperConfiguration.OTEL_LAMBDA_FLUSH_TIMEOUT_ENV_KEY,
      value = "123")
  void environmentFallback() {
    try (OpenTelemetrySdk sdk = OpenTelemetrySdk.builder().build()) {
      assertThat(WrapperConfiguration.flushTimeout(sdk)).isEqualTo(Duration.ofMillis(123));
    }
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
