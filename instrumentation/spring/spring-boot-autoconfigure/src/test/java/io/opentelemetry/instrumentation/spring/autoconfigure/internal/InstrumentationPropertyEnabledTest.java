/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.autoconfigure.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import io.opentelemetry.api.OpenTelemetry;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class InstrumentationPropertyEnabledTest {

  @ParameterizedTest
  @MethodSource("enablementCases")
  void appliesSharedEnablement(
      Boolean explicit, Boolean commonDefault, boolean expectedDefault, boolean expectedOptIn) {
    ApplicationContextRunner runner =
        new ApplicationContextRunner()
            .withBean(OpenTelemetry.class, OpenTelemetry::noop)
            .withUserConfiguration(EnabledByDefault.class, DisabledByDefault.class);
    if (explicit != null) {
      runner =
          runner.withPropertyValues(
              "otel.instrumentation.test-default.enabled=" + explicit,
              "otel.instrumentation.test-opt-in.enabled=" + explicit);
    }
    if (commonDefault != null) {
      runner =
          runner.withPropertyValues("otel.instrumentation.common.default-enabled=" + commonDefault);
    }
    runner.run(context -> {
      assertThat(context).hasNotFailed();
      assertThat(context.getBeansOfType(EnabledByDefault.class)).hasSize(expectedDefault ? 1 : 0);
      assertThat(context.getBeansOfType(DisabledByDefault.class)).hasSize(expectedOptIn ? 1 : 0);
    });
  }

  private static Stream<Arguments> enablementCases() {
    return Stream.of(
        argumentSet("module defaults", null, null, true, false),
        argumentSet("common default enabled", null, true, true, false),
        argumentSet("common default disabled", null, false, false, false),
        argumentSet("explicit enablement", true, null, true, true),
        argumentSet("explicit disablement", false, null, false, false),
        argumentSet("enablement overrides common disablement", true, false, true, true),
        argumentSet("disablement overrides common enablement", false, true, false, false));
  }

  @Configuration(proxyBeanMethods = false)
  @ConditionalOnEnabledInstrumentation(module = "test-default")
  static class EnabledByDefault {}

  @Configuration(proxyBeanMethods = false)
  @ConditionalOnEnabledInstrumentation(module = "test-opt-in", enabledByDefault = false)
  static class DisabledByDefault {}
}
