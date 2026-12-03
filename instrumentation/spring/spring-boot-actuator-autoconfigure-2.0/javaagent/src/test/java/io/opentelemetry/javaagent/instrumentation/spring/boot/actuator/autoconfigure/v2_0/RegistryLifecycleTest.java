/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.boot.actuator.autoconfigure.v2_0;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.composite.CompositeMeterRegistry;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

class RegistryLifecycleTest {

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @RegisterExtension static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void closingContextDoesNotCloseOrDetachSharedRegistry(boolean useGlobalRegistry) {
    MeterRegistry shared =
        Metrics.globalRegistry.getRegistries().stream()
            .filter(registry ->
                registry.getClass().getSimpleName().equals("OpenTelemetryMeterRegistry"))
            .findFirst()
            .get();
    String prefix = "lifecycle." + useGlobalRegistry + ".";
    Counter existing = Metrics.counter(prefix + "existing");
    existing.increment();
    assertCounter(prefix + "existing");

    ConfigurableApplicationContext first = startContext(useGlobalRegistry);
    ConfigurableApplicationContext second = startContext(useGlobalRegistry);
    CompositeMeterRegistry firstWrapper =
        first.getBean("otelMeterRegistry", CompositeMeterRegistry.class);
    CompositeMeterRegistry secondWrapper =
        second.getBean("otelMeterRegistry", CompositeMeterRegistry.class);
    MeterRegistry firstPrimary = first.getBean(MeterRegistry.class);
    MeterRegistry firstOwned =
        first.getBeansOfType(MeterRegistry.class).values().stream()
            .filter(registry -> !(registry instanceof CompositeMeterRegistry))
            .findFirst()
            .get();

    assertThat(firstWrapper).isNotSameAs(secondWrapper);
    assertThat(firstWrapper.getRegistries()).containsExactly(shared);
    assertThat(secondWrapper.getRegistries()).containsExactly(shared);
    assertThat(firstPrimary).isNotSameAs(firstWrapper);
    assertThat(firstPrimary.getClass().getName()).doesNotStartWith("io.opentelemetry.");

    if (!useGlobalRegistry) {
      assertThat(Metrics.globalRegistry.getRegistries())
          .doesNotContain(firstWrapper, secondWrapper, firstOwned, firstPrimary);
    }

    // Boot 2.0 skips composites during global registration. Exercise the same graph as newer
    // Boot versions explicitly too: a direct leaf and multiple composites sharing that leaf.
    Metrics.addRegistry(firstWrapper);
    cleanup.deferCleanup(() -> Metrics.removeRegistry(firstWrapper));
    Metrics.addRegistry(secondWrapper);
    cleanup.deferCleanup(() -> Metrics.removeRegistry(secondWrapper));

    testing.clearData();
    existing.increment();
    assertCounter(prefix + "existing");

    first.close();
    assertThat(firstWrapper.isClosed()).isTrue();
    assertThat(firstWrapper.getRegistries()).isEmpty();
    assertThat(firstPrimary.isClosed()).isTrue();
    assertThat(firstOwned.isClosed()).isTrue();
    assertThat(shared.isClosed()).isFalse();
    assertThat(secondWrapper.isClosed()).isFalse();
    assertThat(Metrics.globalRegistry.getRegistries()).contains(shared);
    assertThat(secondWrapper.getRegistries()).containsExactly(shared);

    testing.clearData();
    existing.increment();
    Metrics.counter(prefix + "new").increment();
    second.getBean(MeterRegistry.class).counter(prefix + "survivor").increment();
    secondWrapper.counter(prefix + "wrapper").increment();
    assertCounter(prefix + "existing");
    assertCounter(prefix + "new");
    assertCounter(prefix + "survivor");
    assertCounter(prefix + "wrapper");

    second.close();
    assertThat(secondWrapper.isClosed()).isTrue();
    assertThat(shared.isClosed()).isFalse();
    assertThat(Metrics.globalRegistry.getRegistries()).contains(shared);

    testing.clearData();
    existing.increment();
    Metrics.counter(prefix + "after-all-contexts").increment();
    assertCounter(prefix + "existing");
    assertCounter(prefix + "after-all-contexts");
  }

  private static ConfigurableApplicationContext startContext(boolean useGlobalRegistry) {
    ConfigurableApplicationContext context =
        new SpringApplication(SpringApp.class)
            .run("--management.metrics.use-global-registry=" + useGlobalRegistry);
    cleanup.deferCleanup(context);
    return context;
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
                            .hasPointsSatisfying(
                                point -> point.hasValue(1).hasAttributes(Attributes.empty())))));
  }
}
