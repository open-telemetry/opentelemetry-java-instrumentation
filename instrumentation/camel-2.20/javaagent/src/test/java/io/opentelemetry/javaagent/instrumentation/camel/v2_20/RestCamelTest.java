/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.camel.v2_20;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.instrumentation.testing.util.InstrumentationScopeAssertions.hasScopeSchemaUrl;
import static io.opentelemetry.instrumentation.testing.util.TestServerServiceMapping.expectedMappedServiceName;
import static io.opentelemetry.javaagent.instrumentation.camel.v2_20.ExperimentalTest.experimental;
import static io.opentelemetry.javaagent.instrumentation.camel.v2_20.ExperimentalTest.experimentalSatisfies;
import static io.opentelemetry.javaagent.instrumentation.camel.v2_20.SuppressionTest.addNestedHttpClientSpan;
import static io.opentelemetry.javaagent.instrumentation.camel.v2_20.SuppressionTest.nestedHttpClientSpans;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.satisfies;
import static io.opentelemetry.semconv.ClientAttributes.CLIENT_ADDRESS;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_ROUTE;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PEER_ADDRESS;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PEER_PORT;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PROTOCOL_VERSION;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.UrlAttributes.URL_FULL;
import static io.opentelemetry.semconv.UrlAttributes.URL_PATH;
import static io.opentelemetry.semconv.UrlAttributes.URL_SCHEME;
import static io.opentelemetry.semconv.UserAgentAttributes.USER_AGENT_ORIGINAL;

import com.google.common.collect.ImmutableMap;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpServerUsingTest;
import io.opentelemetry.instrumentation.testing.junit.http.HttpServerInstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.SpanDataAssert;
import io.opentelemetry.semconv.SchemaUrls;
import io.opentelemetry.testing.internal.armeria.common.AggregatedHttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.apache.camel.CamelContext;
import org.apache.camel.ProducerTemplate;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

class RestCamelTest extends AbstractHttpServerUsingTest<ConfigurableApplicationContext> {

  @RegisterExtension
  static final InstrumentationExtension testing = HttpServerInstrumentationExtension.forAgent();

  private ConfigurableApplicationContext appContext;

  @Override
  protected ConfigurableApplicationContext setupServer() {
    SpringApplication app = new SpringApplication(RestConfig.class);
    app.setDefaultProperties(ImmutableMap.of("restServer.port", port));
    appContext = app.run();
    return appContext;
  }

  @Override
  protected void stopServer(ConfigurableApplicationContext ctx) {
    ctx.close();
  }

  @Override
  protected String getContextPath() {
    return "";
  }

  @BeforeAll
  protected void setUp() {
    startServer();
  }

  @AfterAll
  protected void cleanUp() {
    cleanupServer();
  }

  @ParameterizedTest
  @CsvSource({"404, UNSET", "500, ERROR"})
  void inboundRestResponseUsesServerStatusRules(int responseCode, StatusCode expectedStatus) {
    String path = "/status/" + responseCode;
    AggregatedHttpResponse response =
        client.get(h1Address.resolve(path).toString()).aggregate().join();

    assertThat(response.status().code()).isEqualTo(responseCode);
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span ->
                span.hasName("GET /status/{code}")
                    .hasKind(SpanKind.SERVER)
                    .hasNoParent()
                    .hasStatusSatisfying(status -> status.hasCode(expectedStatus))
                    .hasAttribute(HTTP_RESPONSE_STATUS_CODE, (long) responseCode),
            span ->
                span.hasName("GET /status/{code}")
                    .hasKind(SpanKind.INTERNAL)
                    .hasParent(trace.getSpan(0))
                    .hasStatusSatisfying(status -> status.hasCode(expectedStatus))
                    .hasAttributesSatisfyingExactly(
                        equalTo(HTTP_REQUEST_METHOD, "GET"),
                        equalTo(HTTP_RESPONSE_STATUS_CODE, responseCode),
                        equalTo(URL_FULL, address.resolve(path).toString()),
                        experimentalSatisfies(
                            stringKey("camel.uri"), val -> val.isInstanceOf(String.class)))
                    .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_41_0)),
            span -> span.hasName("status").hasKind(SpanKind.INTERNAL).hasParent(trace.getSpan(1))));
  }

  @Test
  void restComponentServerAndClientCallWithJettyBackend() {
    CamelContext camelContext = appContext.getBean(CamelContext.class);
    ProducerTemplate template = camelContext.createProducerTemplate();

    // run client and server in separate threads to simulate "real" rest client/server call
    new Thread(() ->
        template.sendBodyAndHeaders(
            "direct:start", null, ImmutableMap.of("module", "firstModule", "unitId", "unitOne")))
        .start();

    testing.waitAndAssertTraces(trace -> {
      int nested = nestedHttpClientSpans();
      List<Consumer<SpanDataAssert>> assertions = new ArrayList<>();
      assertions.add(span ->
          span.hasName("start")
              .hasKind(SpanKind.INTERNAL)
              .hasAttributesSatisfyingExactly(
                  equalTo(stringKey("camel.uri"), experimental("direct://start")))
              .satisfies(hasScopeSchemaUrl(null)));
      assertions.add(span ->
          span.hasName("GET")
              .hasKind(SpanKind.CLIENT)
              .hasParent(trace.getSpan(0))
              .hasAttributesSatisfyingExactly(
                  equalTo(
                      stringKey("camel.uri"),
                      experimental("rest://get:api/%7Bmodule%7D/unit/%7BunitId%7D")),
                  equalTo(HTTP_REQUEST_METHOD, "GET"),
                  equalTo(HTTP_RESPONSE_STATUS_CODE, 200L))
              .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_41_0)));
      addNestedHttpClientSpan(
          assertions,
          "GET",
          "http://localhost:" + port + "/api/firstModule/unit/unitOne",
          "localhost",
          port,
          expectedMappedServiceName(),
          trace.getSpan(1));
      assertions.add(span ->
          span.hasName("GET /api/{module}/unit/{unitId}")
              .hasKind(SpanKind.SERVER)
              .hasParent(trace.getSpan(1 + nested))
              .hasAttributesSatisfyingExactly(
                  equalTo(URL_SCHEME, "http"),
                  equalTo(URL_PATH, "/api/firstModule/unit/unitOne"),
                  equalTo(HTTP_RESPONSE_STATUS_CODE, 200L),
                  equalTo(HTTP_REQUEST_METHOD, "GET"),
                  equalTo(HTTP_ROUTE, "/api/{module}/unit/{unitId}"),
                  equalTo(NETWORK_PROTOCOL_VERSION, "1.1"),
                  equalTo(SERVER_ADDRESS, "localhost"),
                  equalTo(SERVER_PORT, Long.valueOf(port)),
                  equalTo(CLIENT_ADDRESS, "127.0.0.1"),
                  equalTo(NETWORK_PEER_ADDRESS, "127.0.0.1"),
                  satisfies(USER_AGENT_ORIGINAL, val -> val.isInstanceOf(String.class)),
                  satisfies(NETWORK_PEER_PORT, val -> val.isInstanceOf(Long.class))));
      assertions.add(span ->
          span.hasName("GET /api/{module}/unit/{unitId}")
              .hasKind(SpanKind.INTERNAL)
              .hasParent(trace.getSpan(2 + nested))
              .hasAttributesSatisfyingExactly(
                  equalTo(HTTP_REQUEST_METHOD, "GET"),
                  equalTo(URL_FULL, "http://localhost:" + port + "/api/firstModule/unit/unitOne"),
                  experimentalSatisfies(
                      stringKey("camel.uri"), val -> val.isInstanceOf(String.class)))
              .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_41_0)));
      assertions.add(span ->
          span.hasName("moduleUnit")
              .hasKind(SpanKind.INTERNAL)
              .hasParent(trace.getSpan(3 + nested))
              .hasAttributesSatisfyingExactly(
                  equalTo(stringKey("camel.uri"), experimental("direct://moduleUnit")))
              .satisfies(hasScopeSchemaUrl(null)));
      trace.hasSpansSatisfyingExactly(assertions);
    });
  }
}
