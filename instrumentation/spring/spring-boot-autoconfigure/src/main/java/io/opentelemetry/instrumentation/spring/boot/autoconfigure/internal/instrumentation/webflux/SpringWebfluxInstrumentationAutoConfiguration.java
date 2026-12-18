/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.boot.autoconfigure.internal.instrumentation.webflux;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.spring.boot.autoconfigure.internal.ConditionalOnEnabledInstrumentation;
import io.opentelemetry.instrumentation.spring.cloud.gateway.v3_0.SpringCloudGatewayRouteGetter;
import io.opentelemetry.instrumentation.spring.webflux.v5_3.SpringWebfluxClientTelemetry;
import io.opentelemetry.instrumentation.spring.webflux.v5_3.SpringWebfluxServerTelemetry;
import io.opentelemetry.instrumentation.spring.webflux.v5_3.SpringWebfluxServerTelemetryBuilder;
import io.opentelemetry.instrumentation.spring.webflux.v5_3.internal.SpringWebfluxBuilderUtil;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.web.reactive.function.client.WebClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.WebFilter;

/**
 * Configures {@link WebClient} for tracing.
 *
 * <p>Adds OpenTelemetry instrumentation to WebClient beans after initialization.
 *
 * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
 * at any time.
 */
@ConditionalOnEnabledInstrumentation(module = "spring-webflux")
@ConditionalOnClass(WebClient.class)
@Configuration
public class SpringWebfluxInstrumentationAutoConfiguration {

  public SpringWebfluxInstrumentationAutoConfiguration() {}

  // static to avoid "is not eligible for getting processed by all BeanPostProcessors" warning
  @Bean
  static WebClientBeanPostProcessor otelWebClientBeanPostProcessor(
      ObjectProvider<OpenTelemetry> openTelemetryProvider) {
    return new WebClientBeanPostProcessor(openTelemetryProvider);
  }

  @Bean
  WebFilter telemetryFilter(
      OpenTelemetry openTelemetry, ObjectProvider<SpringCloudGatewayRouteGetter> routeGetter) {
    SpringWebfluxServerTelemetryBuilder builder =
        SpringWebfluxBuilderUtil.applyServerCommonConfig(
            SpringWebfluxServerTelemetry.builder(openTelemetry), openTelemetry);
    routeGetter.ifAvailable(builder::setRouteFallback);
    return builder.build().createWebFilterAndRegisterReactorHook();
  }

  @Configuration
  @ConditionalOnClass(WebClientCustomizer.class)
  static class OpentelemetryWebClientCustomizerConfiguration {

    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE + 10)
    WebClientCustomizer otelWebClientCustomizer(OpenTelemetry openTelemetry) {
      SpringWebfluxClientTelemetry webfluxClientTelemetry =
          WebClientBeanPostProcessor.getWebfluxClientTelemetry(openTelemetry);
      return builder -> builder.filter(webfluxClientTelemetry.createFilter());
    }
  }
}
