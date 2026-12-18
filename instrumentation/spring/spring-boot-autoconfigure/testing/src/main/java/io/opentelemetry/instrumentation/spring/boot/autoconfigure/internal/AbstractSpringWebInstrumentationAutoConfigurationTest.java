/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.boot.autoconfigure.internal;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.spring.boot.autoconfigure.internal.instrumentation.web.RestTemplateBeanPostProcessor;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.client.RestTemplate;

public abstract class AbstractSpringWebInstrumentationAutoConfigurationTest {

  protected abstract AutoConfigurations autoConfigurations();

  private final ApplicationContextRunner contextRunner =
      new ApplicationContextRunner()
          .withBean(OpenTelemetry.class, OpenTelemetry::noop)
          .withBean(RestTemplate.class, RestTemplate::new)
          .withConfiguration(autoConfigurations());

  /**
   * Tests that a user-created {@link RestTemplate} bean is instrumented.
   *
   * <pre>{@code
   * @Bean public RestTemplate restTemplate() {
   *     return new RestTemplate();
   * }
   * }</pre>
   */
  @Test
  void instrumentsUserCreatedRestTemplate() {
    contextRunner.run(context -> {
      assertThat(
              context.getBean(
                  "otelRestTemplateBeanPostProcessor", RestTemplateBeanPostProcessor.class))
          .isNotNull();

      assertThat(context.getBean(RestTemplate.class).getInterceptors())
          .filteredOn(
              rti -> rti.getClass().getName().startsWith("io.opentelemetry.instrumentation"))
          .hasSize(1);
    });
  }

  @Test
  void defaultConfiguration() {
    contextRunner.run(context ->
        assertThat(
                context.getBean(
                    "otelRestTemplateBeanPostProcessor", RestTemplateBeanPostProcessor.class))
            .isNotNull());
  }
}
