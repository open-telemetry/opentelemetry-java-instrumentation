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
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class InstrumentationPropertyEnabledTest {

  @ParameterizedTest
  @MethodSource("declarativeEnablementCases")
  void appliesSharedDeclarativeEnablement(
      String[] properties, boolean expectedDefault, boolean expectedOptIn) {
    new ApplicationContextRunner()
        .withInitializer(new ConfigDataApplicationContextInitializer())
        .withBean(OpenTelemetry.class, OpenTelemetry::noop)
        .withUserConfiguration(EnabledByDefault.class, DisabledByDefault.class)
        .withPropertyValues(properties)
        .run(context -> {
          assertThat(context).hasNotFailed();
          assertThat(context.getBeansOfType(EnabledByDefault.class)).hasSize(expectedDefault ? 1 : 0);
          assertThat(context.getBeansOfType(DisabledByDefault.class)).hasSize(expectedOptIn ? 1 : 0);
        });
  }

  private static Stream<Arguments> declarativeEnablementCases() {
    String prefix = "otel.distribution.spring_starter.instrumentation.";
    return Stream.of(
        argumentSet("module defaults", new String[0], true, false),
        argumentSet(
            "common default enabled", new String[] {prefix + "default_enabled=true"}, true, false),
        argumentSet(
            "common default disabled", new String[] {prefix + "default_enabled=false"}, false, false),
        argumentSet(
            "explicit enablement overrides common disablement",
            new String[] {
              prefix + "default_enabled=false", prefix + "enabled=test_default,test_opt_in"
            },
            true,
            true),
        argumentSet(
            "explicit disablement",
            new String[] {prefix + "disabled=test_default,test_opt_in"},
            false,
            false),
        argumentSet(
            "indexed enablement overrides common disablement",
            new String[] {
              prefix + "default_enabled=false",
              prefix + "enabled[0]=test_default",
              prefix + "enabled[1]=test_opt_in"
            },
            true,
            true),
        argumentSet(
            "indexed disablement",
            new String[] {prefix + "disabled[0]=test_default", prefix + "disabled[1]=test_opt_in"},
            false,
            false),
        argumentSet(
            "disablement wins over enablement",
            new String[] {
              prefix + "enabled=test_default,test_opt_in",
              prefix + "disabled=test_default,test_opt_in"
            },
            false,
            false));
  }

  @Configuration(proxyBeanMethods = false)
  @ConditionalOnEnabledInstrumentation(module = "test-default")
  static class EnabledByDefault {}

  @Configuration(proxyBeanMethods = false)
  @ConditionalOnEnabledInstrumentation(module = "test-opt-in", enabledByDefault = false)
  static class DisabledByDefault {}
}
