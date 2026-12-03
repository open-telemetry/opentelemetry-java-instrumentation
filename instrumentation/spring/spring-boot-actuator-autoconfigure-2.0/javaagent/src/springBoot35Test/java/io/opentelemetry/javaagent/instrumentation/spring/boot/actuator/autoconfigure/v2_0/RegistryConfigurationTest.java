/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.boot.actuator.autoconfigure.v2_0;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.binder.MeterBinder;
import io.micrometer.core.instrument.config.MeterFilter;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.actuate.autoconfigure.metrics.MeterRegistryCustomizer;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

class RegistryConfigurationTest {

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void configuresSharedLeafRatherThanNestedComposite(boolean useGlobalRegistry) {
    String prefix = "configuration." + useGlobalRegistry + ".";
    try (ConfigurableApplicationContext context =
        new SpringApplication(App.class)
            .run(
                "--management.metrics.use-global-registry=" + useGlobalRegistry,
                "--regression.prefix=" + prefix)) {
      MeterRegistry wrapper = context.getBean("otelMeterRegistry", MeterRegistry.class);
      MeterRegistry shared =
          Metrics.globalRegistry.getRegistries().stream()
              .filter(registry ->
                  registry.getClass().getSimpleName().equals("OpenTelemetryMeterRegistry"))
              .findFirst()
              .get();
      assertThat(context.getBean(App.class).customized).contains(shared).doesNotContain(wrapper);
      assertThat(
              context.getBean(App.class).customized.stream().filter(registry -> registry == shared))
          .hasSize(1);

      context.getBean(MeterRegistry.class).counter(prefix + "application").increment();
      Metrics.counter(prefix + "global").increment();

      assertCounter(prefix + "binder.filtered");
      assertCounter(prefix + "application.filtered");
      assertCounter(prefix + "global.filtered");
    }
  }

  private static void assertCounter(String name) {
    testing.waitAndAssertMetrics(
        "io.opentelemetry.micrometer-1.5",
        name,
        metrics ->
            metrics.satisfiesExactly(metric ->
                assertThat(metric)
                    .hasDoubleSumSatisfying(sum ->
                        sum.isMonotonic()
                            .hasPointsSatisfying(point ->
                                point
                                    .hasValue(1)
                                    .hasAttributes(
                                        Attributes.of(stringKey("customized"), "true"))))));
  }

  @Configuration
  @EnableAutoConfiguration
  static class App {
    private final List<MeterRegistry> customized = new ArrayList<>();

    @Bean
    MeterRegistryCustomizer<MeterRegistry> customizer(
        @Value("${regression.prefix}") String prefix) {
      return registry -> {
        customized.add(registry);
        registry
            .config()
            .meterFilter(
                new MeterFilter() {
                  @Override
                  public Meter.Id map(Meter.Id id) {
                    return id.getName().startsWith(prefix)
                        ? id.withTag(Tag.of("customized", "true"))
                        : id;
                  }
                });
      };
    }

    @Bean
    MeterFilter filter(@Value("${regression.prefix}") String prefix) {
      return rename(prefix, ".filtered");
    }

    @Bean
    MeterBinder binder(@Value("${regression.prefix}") String prefix) {
      return registry -> registry.counter(prefix + "binder").increment();
    }

    private static MeterFilter rename(String prefix, String suffix) {
      return new MeterFilter() {
        @Override
        public Meter.Id map(Meter.Id id) {
          return id.getName().startsWith(prefix) ? id.withName(id.getName() + suffix) : id;
        }
      };
    }
  }
}
