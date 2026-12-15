/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.cloud.gateway.common;

import static io.opentelemetry.api.common.AttributeKey.longKey;
import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.AttributeAssertion;
import io.opentelemetry.testing.internal.armeria.client.WebClient;
import io.opentelemetry.testing.internal.armeria.common.AggregatedHttpResponse;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Value;

public abstract class AbstractRouteMappingTest {
  protected static final boolean EXPERIMENTAL_ATTRIBUTES =
      Boolean.getBoolean("otel.instrumentation.spring-cloud-gateway.experimental-span-attributes");

  @RegisterExtension
  protected static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Value("${local.server.port}")
  private int port;

  protected WebClient client;

  protected static final String WEBFLUX_SPAN_NAME = "FilteringWebHandler.handle";

  protected String getSpanName() {
    return "POST";
  }

  protected String getInternalSpanName() {
    return WEBFLUX_SPAN_NAME;
  }

  protected List<AttributeAssertion> getExpectedAttributes() {
    // Global filter is not route filter, so filter size should be 0.
    return buildAttributeAssertions("h1c://mock.response", 2023, 0);
  }

  @BeforeEach
  void beforeEach() {
    client = WebClient.builder("h1c://localhost:" + port).followRedirects().build();
  }

  @Test
  void testGatewayRouteMapping() {
    String requestBody = "gateway";
    AggregatedHttpResponse response = client.post("/gateway/echo", requestBody).aggregate().join();
    assertThat(response.status().code()).isEqualTo(200);
    assertThat(response.contentUtf8()).isEqualTo(requestBody);
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span ->
                span.hasName(getSpanName())
                    .hasKind(SpanKind.SERVER)
                    .hasAttributesSatisfying(getExpectedAttributes()),
            span -> span.hasName(getInternalSpanName()).hasKind(SpanKind.INTERNAL)));
  }

  @Test
  void testRandomUuidRouteFiltering() {
    String requestBody = "gateway";
    AggregatedHttpResponse response = client.post("/uuid/echo", requestBody).aggregate().join();
    assertThat(response.status().code()).isEqualTo(200);
    assertThat(response.contentUtf8()).isEqualTo(requestBody);
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span ->
                span.hasName(getRandomUuidSpanName())
                    .hasKind(SpanKind.SERVER)
                    .hasAttributesSatisfying(getRandomUuidExpectedAttributes()),
            span -> span.hasName(getInternalSpanName()).hasKind(SpanKind.INTERNAL)));
  }

  @Test
  void testFakeUuidRouteNotFiltered() {
    String requestBody = "gateway";
    String routeId = "ffffffff-ffff-ffff-ffff-ffff";
    AggregatedHttpResponse response = client.post("/fake/echo", requestBody).aggregate().join();
    assertThat(response.status().code()).isEqualTo(200);
    assertThat(response.contentUtf8()).isEqualTo(requestBody);
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span ->
                span.hasName(getFakeUuidSpanName(routeId))
                    .hasKind(SpanKind.SERVER)
                    .hasAttributesSatisfying(getFakeUuidExpectedAttributes(routeId)),
            span -> span.hasName(getInternalSpanName()).hasKind(SpanKind.INTERNAL)));
  }

  protected String getRandomUuidSpanName() {
    return "POST";
  }

  protected List<AttributeAssertion> getRandomUuidExpectedAttributes() {
    return buildAttributeAssertions("h1c://mock.uuid", 0, 0);
  }

  protected String getFakeUuidSpanName(String routeId) {
    return "POST " + routeId;
  }

  protected List<AttributeAssertion> getFakeUuidExpectedAttributes(String routeId) {
    return buildAttributeAssertions(routeId, "h1c://mock.fake", 0, 0);
  }

  protected List<AttributeAssertion> buildAttributeAssertions(
      String routeId, String uri, int order, int filterSize) {
    List<AttributeAssertion> assertions = new ArrayList<>();
    assertions.add(
        equalTo(
            stringKey("spring-cloud-gateway.route.id"), EXPERIMENTAL_ATTRIBUTES ? routeId : null));
    assertions.add(
        equalTo(stringKey("spring-cloud-gateway.route.uri"), EXPERIMENTAL_ATTRIBUTES ? uri : null));
    assertions.add(
        equalTo(
            longKey("spring-cloud-gateway.route.order"),
            EXPERIMENTAL_ATTRIBUTES ? (long) order : null));
    assertions.add(
        equalTo(
            longKey("spring-cloud-gateway.route.filter.size"),
            EXPERIMENTAL_ATTRIBUTES ? (long) filterSize : null));
    return assertions;
  }

  protected List<AttributeAssertion> buildAttributeAssertions(
      String uri, int order, int filterSize) {
    List<AttributeAssertion> assertions = new ArrayList<>();
    assertions.add(
        equalTo(stringKey("spring-cloud-gateway.route.uri"), EXPERIMENTAL_ATTRIBUTES ? uri : null));
    assertions.add(
        equalTo(
            longKey("spring-cloud-gateway.route.order"),
            EXPERIMENTAL_ATTRIBUTES ? (long) order : null));
    assertions.add(
        equalTo(
            longKey("spring-cloud-gateway.route.filter.size"),
            EXPERIMENTAL_ATTRIBUTES ? (long) filterSize : null));
    return assertions;
  }
}
