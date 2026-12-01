/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.autoconfigure;

import static java.util.Collections.singletonMap;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.exporter.logging.LoggingSpanExporter;
import io.opentelemetry.sdk.autoconfigure.declarativeconfig.DeclarativeConfigurationCustomizerProvider;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.MapPropertySource;

class DeclarativeSpanLoggingTest {

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withInitializer(new ConfigDataApplicationContextInitializer())
          .withConfiguration(AutoConfigurations.of(OpenTelemetryAutoConfiguration.class));

  // Spring resolves configuration as Strings. The bootstrap customizer must use typed-getter
  // conversion without depending on the ConfigProvider bean backed by the completed SDK.
  @Test
  void debugEnabled() {
    List<LoggingSpanExporter> exporters = new ArrayList<>();
    DeclarativeConfigurationCustomizerProvider recordExporters =
        customizer ->
            customizer.addSpanExporterCustomizer(
                LoggingSpanExporter.class,
                (exporter, config) -> {
                  exporters.add(exporter);
                  return exporter;
                });
    runner
        .withBean(DeclarativeConfigurationCustomizerProvider.class, () -> recordExporters)
        .withPropertyValues("otel.instrumentation/development.java.spring_starter.debug=true")
        .run(context -> {
          assertThat(context).hasSingleBean(OpenTelemetry.class);
          assertThat(exporters).hasSize(1);
        });
  }

  @Test
  void debugDisabled() {
    runner
        .withPropertyValues("otel.instrumentation/development.java.spring_starter.debug=false")
        .run(context ->
            assertThat(context.getBean(OpenTelemetry.class).toString())
                .doesNotContain("LoggingSpanExporter"));
  }

  @Test
  void debugUnset() {
    runner.run(context ->
        assertThat(context.getBean(OpenTelemetry.class).toString())
            .doesNotContain("LoggingSpanExporter"));
  }

  @Test
  void systemPropertyOverridesDebug() {
    runner
        .withInitializer(context ->
            context
                .getEnvironment()
                .getPropertySources()
                .addLast(
                    new MapPropertySource(
                        "applicationConfig",
                        singletonMap(
                            "otel.instrumentation/development.java.spring_starter.debug", "true"))))
        .withSystemProperties("otel.instrumentation/development.java.spring_starter.debug=false")
        .run(context ->
            assertThat(context.getBean(OpenTelemetry.class).toString())
                .doesNotContain("LoggingSpanExporter"));
  }

  @Test
  void loggingExporterMissing() {
    runner
        .withClassLoader(new FilteredClassLoader(LoggingSpanExporter.class))
        .withPropertyValues("otel.instrumentation/development.java.spring_starter.debug=true")
        .run(context -> {
          assertThat(context).hasNotFailed().doesNotHaveBean("spanLoggingCustomizerProvider");
          assertThat(context.getBean(OpenTelemetry.class).toString())
              .doesNotContain("LoggingSpanExporter");
        });
  }
}
