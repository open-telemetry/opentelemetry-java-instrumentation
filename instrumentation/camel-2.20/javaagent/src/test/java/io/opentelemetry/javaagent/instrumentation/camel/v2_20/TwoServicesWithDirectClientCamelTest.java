/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.camel.v2_20;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.instrumentation.testing.util.TestServerServiceMapping.expectedMappedServiceName;
import static io.opentelemetry.javaagent.instrumentation.camel.v2_20.ExperimentalTest.experimental;
import static io.opentelemetry.javaagent.instrumentation.camel.v2_20.SuppressionTest.addNestedHttpClientSpan;
import static io.opentelemetry.javaagent.instrumentation.camel.v2_20.SuppressionTest.nestedHttpClientSpans;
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
import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableMap;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.test.utils.PortUtils;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpServerUsingTest;
import io.opentelemetry.instrumentation.testing.junit.http.HttpServerInstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.SpanDataAssert;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.apache.camel.CamelContext;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

class TwoServicesWithDirectClientCamelTest
    extends AbstractHttpServerUsingTest<ConfigurableApplicationContext> {
  @RegisterExtension
  static final InstrumentationExtension testing = HttpServerInstrumentationExtension.forAgent();

  @RegisterExtension static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  private static CamelContext clientContext;

  private static Integer portOne;

  private static Integer portTwo;

  @Override
  protected ConfigurableApplicationContext setupServer() {
    portOne = port;
    portTwo = PortUtils.findOpenPort();
    SpringApplication app = new SpringApplication(TwoServicesConfig.class);
    app.setDefaultProperties(
        ImmutableMap.of("service.one.port", portOne, "service.two.port", portTwo));
    return app.run();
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
    cleanup.deferAfterAll(this::cleanupServer);
  }

  void createAndStartClient() throws Exception {
    clientContext = new DefaultCamelContext();
    cleanup.deferCleanup(clientContext::stop);
    clientContext.addRoutes(
        new RouteBuilder() {
          @Override
          public void configure() {
            from("direct:input")
                .log("SENT Client request")
                .to("http://localhost:" + portOne + "/serviceOne")
                .log("RECEIVED Client response");
          }
        });
    clientContext.start();
  }

  @Test
  void twoCamelServiceSpans() throws Exception {
    createAndStartClient();

    ProducerTemplate template = clientContext.createProducerTemplate();

    template.sendBody("direct:input", "Example request");

    testing.waitAndAssertTraces(trace -> {
      int nested = nestedHttpClientSpans();
      List<Consumer<SpanDataAssert>> assertions = new ArrayList<>();
      assertions.add(span ->
          span.hasName("input")
              .hasKind(SpanKind.INTERNAL)
              .hasNoParent()
              .hasAttributesSatisfyingExactly(
                  equalTo(stringKey("camel.uri"), experimental("direct://input"))));
      assertions.add(span ->
          span.hasName("POST")
              .hasKind(SpanKind.CLIENT)
              .hasParent(trace.getSpan(0))
              .hasAttributesSatisfyingExactly(
                  equalTo(HTTP_REQUEST_METHOD, "POST"),
                  equalTo(URL_FULL, "http://localhost:" + portOne + "/serviceOne"),
                  equalTo(HTTP_RESPONSE_STATUS_CODE, 200L),
                  equalTo(
                      stringKey("camel.uri"),
                      experimental("http://localhost:" + portOne + "/serviceOne"))));
      addNestedHttpClientSpan(
          assertions,
          "POST",
          "http://localhost:" + portOne + "/serviceOne",
          "localhost",
          portOne,
          expectedMappedServiceName(),
          trace.getSpan(1));
      assertions.add(span ->
          span.hasName("POST /serviceOne")
              .hasKind(SpanKind.SERVER)
              .hasParent(trace.getSpan(1 + nested))
              .hasAttributesSatisfyingExactly(
                  equalTo(HTTP_REQUEST_METHOD, "POST"),
                  equalTo(URL_FULL, "http://localhost:" + portOne + "/serviceOne"),
                  equalTo(HTTP_RESPONSE_STATUS_CODE, 200L),
                  equalTo(
                      stringKey("camel.uri"),
                      experimental("http://0.0.0.0:" + portOne + "/serviceOne"))));
      assertions.add(span ->
          span.hasName("POST")
              .hasKind(SpanKind.CLIENT)
              .hasParent(trace.getSpan(2 + nested))
              .hasAttributesSatisfyingExactly(
                  equalTo(HTTP_REQUEST_METHOD, "POST"),
                  equalTo(URL_FULL, "http://127.0.0.1:" + portTwo + "/serviceTwo"),
                  equalTo(HTTP_RESPONSE_STATUS_CODE, 200L),
                  equalTo(
                      stringKey("camel.uri"),
                      experimental("http://127.0.0.1:" + portTwo + "/serviceTwo"))));
      addNestedHttpClientSpan(
          assertions,
          "POST",
          "http://127.0.0.1:" + portTwo + "/serviceTwo",
          "127.0.0.1",
          portTwo,
          expectedMappedServiceName(),
          trace.getSpan(3 + nested));
      assertions.add(span ->
          span.hasName("POST /serviceTwo")
              .hasKind(SpanKind.SERVER)
              .hasParent(trace.getSpan(3 + 2 * nested))
              .hasAttributesSatisfyingExactly(
                  equalTo(HTTP_REQUEST_METHOD, "POST"),
                  equalTo(HTTP_RESPONSE_STATUS_CODE, 200L),
                  equalTo(URL_SCHEME, "http"),
                  equalTo(URL_PATH, "/serviceTwo"),
                  equalTo(USER_AGENT_ORIGINAL, "Jakarta Commons-HttpClient/3.1"),
                  equalTo(HTTP_ROUTE, "/serviceTwo"),
                  equalTo(NETWORK_PROTOCOL_VERSION, "1.1"),
                  equalTo(SERVER_ADDRESS, "127.0.0.1"),
                  equalTo(SERVER_PORT, portTwo),
                  equalTo(CLIENT_ADDRESS, "127.0.0.1"),
                  equalTo(NETWORK_PEER_ADDRESS, "127.0.0.1"),
                  satisfies(NETWORK_PEER_PORT, val -> val.isInstanceOf(Long.class))));
      assertions.add(span ->
          span.hasName("POST /serviceTwo")
              .hasKind(SpanKind.INTERNAL)
              .hasParent(trace.getSpan(4 + 2 * nested))
              .hasAttributesSatisfyingExactly(
                  equalTo(HTTP_REQUEST_METHOD, "POST"),
                  equalTo(URL_FULL, "http://127.0.0.1:" + portTwo + "/serviceTwo"),
                  equalTo(
                      stringKey("camel.uri"),
                      experimental("jetty:http://0.0.0.0:" + portTwo + "/serviceTwo?arg=value"))));
      trace.hasSpansSatisfyingExactly(assertions);
    });
  }

  @ParameterizedTest
  @ValueSource(strings = {"/ITEMS", "/items/"})
  void jettyPathVariantsUseConfiguredRoute(String path) {
    String server = "localhost:" + portTwo;
    assertThat(client.get("h1c://" + server + path).aggregate().join().contentUtf8())
        .isEqualTo("item");

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span ->
                span.hasName("GET /items")
                    .hasKind(SpanKind.SERVER)
                    .hasAttribute(HTTP_ROUTE, "/items")
                    .hasAttribute(URL_PATH, path),
            span ->
                span.hasName("GET /items")
                    .hasKind(SpanKind.INTERNAL)
                    .hasParent(trace.getSpan(0))
                    .hasAttribute(URL_FULL, "http://" + server + path)));
  }

  @ParameterizedTest
  @ValueSource(strings = {"/items/123", "/items/456"})
  void prefixMatchedRequestPathIsNotARoute(String path) {
    String server = "localhost:" + portTwo;
    assertThat(client.get("h1c://" + server + path).aggregate().join().contentUtf8())
        .isEqualTo("item");

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span ->
                span.hasName("GET /*")
                    .hasKind(SpanKind.SERVER)
                    .hasAttribute(HTTP_ROUTE, "/*")
                    .hasAttribute(URL_PATH, path),
            span ->
                span.hasName("GET")
                    .hasKind(SpanKind.INTERNAL)
                    .hasParent(trace.getSpan(0))
                    .hasAttribute(URL_FULL, "http://" + server + path)));
  }
}
