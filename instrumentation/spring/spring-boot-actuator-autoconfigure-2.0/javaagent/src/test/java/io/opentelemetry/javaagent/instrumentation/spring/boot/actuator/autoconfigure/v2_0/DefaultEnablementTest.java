/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.boot.actuator.autoconfigure.v2_0;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.javaagent.instrumentation.spring.boot.actuator.autoconfigure.v2_0.SpringApp.TestBean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

class DefaultEnablementTest {

  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.micrometer-1.5";
  private static final boolean INSTRUMENTATION_ENABLED =
      Boolean.getBoolean("otel.instrumentation.spring-boot-actuator-autoconfigure.enabled");

  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void defaultEnablement() {
    try (ConfigurableApplicationContext context = new SpringApplication(SpringApp.class).run()) {
      TestBean testBean = context.getBean(TestBean.class);
      testing.runWithSpan("parent", () -> testBean.inc());

      testing.waitAndAssertTraces(
          trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("parent")));

      if (INSTRUMENTATION_ENABLED) {
        testing.waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            metric ->
                metric
                    .hasName("test-counter")
                    .hasDoubleSumSatisfying(sum ->
                        sum.hasPointsSatisfying(point -> point.hasValue(1))));
      } else {
        assertThat(testing.metrics())
            .noneMatch(metric ->
                metric.getInstrumentationScopeInfo().getName().equals(INSTRUMENTATION_NAME));
      }
    }
  }
}
