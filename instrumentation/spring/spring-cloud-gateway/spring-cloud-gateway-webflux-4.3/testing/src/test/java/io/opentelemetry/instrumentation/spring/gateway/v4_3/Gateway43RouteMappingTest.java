/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.gateway.v4_3;

import io.opentelemetry.instrumentation.spring.cloud.gateway.common.AbstractRouteMappingTest;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    classes = {Gateway43TestApplication.class})
class Gateway43RouteMappingTest extends AbstractRouteMappingTest {

  @RegisterExtension
  static final InstrumentationExtension testing =
      AgentInstrumentationExtension.builder()
          .allowAdditionalSpanScopes(
              "io.opentelemetry.netty-4.1", "io.opentelemetry.spring-webflux-5.0")
          .build();

  @Override
  protected InstrumentationExtension testing() {
    return testing;
  }
}
