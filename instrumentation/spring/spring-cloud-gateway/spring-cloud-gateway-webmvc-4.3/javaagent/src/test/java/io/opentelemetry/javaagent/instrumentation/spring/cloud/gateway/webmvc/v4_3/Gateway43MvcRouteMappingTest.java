/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.cloud.gateway.webmvc.v4_3;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;

import io.opentelemetry.instrumentation.spring.cloud.gateway.common.AbstractRouteMappingTest;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.AttributeAssertion;
import java.util.List;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    classes = {Gateway43MvcTestApplication.class})
class Gateway43MvcRouteMappingTest extends AbstractRouteMappingTest {

  @RegisterExtension
  static final InstrumentationExtension testing =
      AgentInstrumentationExtension.builder()
          .allowAdditionalSpanScopes(
              "io.opentelemetry.tomcat-10.0", "io.opentelemetry.spring-webmvc-6.0")
          .build();

  @Override
  protected InstrumentationExtension testing() {
    return testing;
  }

  @Override
  protected String getSpanName() {
    return "POST /gateway/echo";
  }

  @Override
  protected String getInternalSpanName() {
    // WebMVC creates an internal span for the handler filter function
    return "HandlerFilterFunction$$Lambda.<annotation>";
  }

  /**
   * WebMVC variant only has access to route ID at the point of instrumentation. Route URI is set by
   * filters that execute later and is not available when the route method is called. Order and
   * filter size are not available in request attributes.
   */
  @Override
  protected List<AttributeAssertion> getExpectedAttributes() {
    return singletonList(
        experimental.equalTo(stringKey("spring.cloud.gateway.route.id"), "test-route-id"));
  }

  @Override
  protected String getRandomUuidSpanName() {
    // WebMVC uses HTTP route in span name, not gateway route ID
    return "POST /uuid/echo";
  }

  @Override
  protected List<AttributeAssertion> getRandomUuidExpectedAttributes() {
    // The composed router can record another route's ID while looking for a match.
    return emptyList();
  }

  @Override
  protected String getFakeUuidSpanName(String routeId) {
    // WebMVC uses HTTP route in span name, not gateway route ID
    return "POST /fake/echo";
  }

  @Override
  protected List<AttributeAssertion> getFakeUuidExpectedAttributes(String routeId) {
    return singletonList(experimental.equalTo(stringKey("spring.cloud.gateway.route.id"), routeId));
  }
}
