/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.config.bridge;

import static java.util.Collections.singletonMap;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.config.DeclarativeConfigProperties;
import io.opentelemetry.sdk.autoconfigure.spi.internal.DefaultConfigProperties;
import java.time.Duration;
import org.junit.jupiter.api.Test;

@SuppressWarnings("deprecation") // Exercises the published legacy entry points.
class LegacyBridgeCompatibilityTest {

  @Test
  void readsInstrumentationConfigThroughLegacyApi() {
    DeclarativeConfigProperties properties =
        DeclarativeConfigBridge.createInstrumentationConfig(
                DefaultConfigProperties.createFromMap(
                    singletonMap("otel.instrumentation.http.known-methods", "GET,POST")))
            .getInstrumentationConfig();

    assertThat(properties.get("java").get("common").get("http").getString("known_methods"))
        .isEqualTo("GET,POST");
  }

  @Test
  void readsFlattenedConfigThroughLegacyApi() {
    DeclarativeConfigProperties properties =
        DeclarativeConfigBridge.createFlattenedProperties(
            DefaultConfigProperties.createFromMap(
                singletonMap("otel.instrumentation/development.java.example.enabled", "true")),
            "otel.instrumentation/development.");

    assertThat(properties.get("java").get("example").getBoolean("enabled")).isTrue();
  }

  @Test
  void readsFlatDurationThroughLegacyApi() {
    DeclarativeConfigProperties properties =
        DeclarativeConfigBridge.createComponentProperties(
            DefaultConfigProperties.createFromMap(
                singletonMap("otel.inferred.spans.min.duration", "42ms")),
            "otel.inferred.spans.");

    assertThat(DeclarativeConfigDurationUtil.getDuration(properties, "min_duration"))
        .isEqualTo(Duration.ofMillis(42));
  }
}
