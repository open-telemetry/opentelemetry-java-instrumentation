/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.boot.autoconfigure.internal.instrumentation.web;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.spring.boot.autoconfigure.internal.AbstractSpringWebInstrumentationAutoConfigurationTest;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.boot.restclient.autoconfigure.RestTemplateAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.client.RestTemplate;

class SpringWebInstrumentationAutoConfigurationTest
    extends AbstractSpringWebInstrumentationAutoConfigurationTest {

  @Override
  protected AutoConfigurations autoConfigurations() {
    return AutoConfigurations.of(SpringWebInstrumentationSpringBoot4AutoConfiguration.class);
  }

  @Test
  @SuppressWarnings("removal")
  void restTemplateBuilderCustomization() {
    new ApplicationContextRunner()
        .withBean(OpenTelemetry.class, OpenTelemetry::noop)
        .withConfiguration(
            AutoConfigurations.of(
                RestTemplateAutoConfiguration.class,
                SpringWebInstrumentationSpringBoot4AutoConfiguration.class))
        .run(context -> {
          assertThat(context).doesNotHaveBean(RestTemplate.class);
          RestTemplate restTemplate = context.getBean(RestTemplateBuilder.class).build();
          assertThat(restTemplate.getInterceptors())
              .filteredOn(interceptor ->
                  interceptor.getClass().getName().startsWith("io.opentelemetry.instrumentation"))
              .hasSize(1);
        });
  }
}
