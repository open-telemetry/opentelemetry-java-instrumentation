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
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.UrlAttributes.URL_FULL;

import com.google.common.collect.ImmutableMap;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.instrumentation.test.utils.PortUtils;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpServerUsingTest;
import io.opentelemetry.instrumentation.testing.junit.http.HttpServerInstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.SpanDataAssert;
import java.net.ConnectException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

class SingleServiceCamelTest extends AbstractHttpServerUsingTest<ConfigurableApplicationContext> {

  @RegisterExtension
  static final InstrumentationExtension testing = HttpServerInstrumentationExtension.forAgent();

  private ConfigurableApplicationContext appContext;

  @Override
  protected ConfigurableApplicationContext setupServer() {
    SpringApplication app = new SpringApplication(SingleServiceConfig.class);
    app.setDefaultProperties(ImmutableMap.of("camelService.port", port));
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

  @Test
  void singleCamelServiceSpan() {
    URI h1RequestUrl = h1Address.resolve("/camelService");
    URI requestUrl = address.resolve("/camelService");

    client.post(h1RequestUrl.toString(), "testContent").aggregate().join();

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("POST /camelService")
                .hasKind(SpanKind.SERVER)
                .hasAttributesSatisfyingExactly(
                    equalTo(HTTP_REQUEST_METHOD, "POST"),
                    equalTo(URL_FULL, requestUrl.toString()),
                    equalTo(
                        stringKey("camel.uri"),
                        experimental(requestUrl.toString().replace("localhost", "0.0.0.0"))))));
  }

  @ParameterizedTest
  @CsvSource({"200, UNSET, UNSET", "404, ERROR, UNSET", "500, ERROR, ERROR"})
  void responseStatus(int responseCode, StatusCode clientStatus, StatusCode serverStatus) {
    String url = address.resolve("/status").toString();
    String endpoint = url + "?throwExceptionOnFailure=false";
    ProducerTemplate template = appContext.getBean(ProducerTemplate.class);

    Exchange response =
        template.request(
            endpoint, exchange -> exchange.getIn().setHeader("responseCode", responseCode));

    assertThat(response.getException()).isNull();
    assertThat(response.getOut().getHeader(Exchange.HTTP_RESPONSE_CODE)).isEqualTo(responseCode);
    testing.waitAndAssertTraces(trace -> {
      List<Consumer<SpanDataAssert>> assertions = new ArrayList<>();
      assertions.add(span ->
          span.hasName("GET")
              .hasKind(SpanKind.CLIENT)
              .hasNoParent()
              .hasStatusSatisfying(status -> status.hasCode(clientStatus))
              .hasAttributesSatisfyingExactly(
                  equalTo(stringKey("camel.uri"), experimental(endpoint)),
                  equalTo(HTTP_REQUEST_METHOD, "GET"),
                  equalTo(HTTP_RESPONSE_STATUS_CODE, responseCode),
                  equalTo(URL_FULL, endpoint)));
      if (nestedHttpClientSpans() != 0) {
        assertions.add(
            span -> span.hasName("GET").hasKind(SpanKind.CLIENT).hasParent(trace.getSpan(0)));
      }
      assertions.add(span ->
          span.hasName("GET /status")
              .hasKind(SpanKind.SERVER)
              .hasParent(trace.getSpan(nestedHttpClientSpans()))
              .hasStatusSatisfying(status -> status.hasCode(serverStatus))
              .hasAttributesSatisfyingExactly(
                  equalTo(
                      stringKey("camel.uri"), experimental(url.replace("localhost", "0.0.0.0"))),
                  equalTo(HTTP_REQUEST_METHOD, "GET"),
                  equalTo(HTTP_RESPONSE_STATUS_CODE, responseCode),
                  equalTo(URL_FULL, url)));
      trace.hasSpansSatisfyingExactly(assertions);
    });
  }

  @Test
  void failedRequestDoesNotRecordStaleResponseStatus() {
    String url = "http://localhost:" + PortUtils.UNUSABLE_PORT + "/status";
    ProducerTemplate template = appContext.getBean(ProducerTemplate.class);

    Exchange response =
        template.request(
            url, exchange -> exchange.getIn().setHeader(Exchange.HTTP_RESPONSE_CODE, 200));

    assertThat(response.getException()).isInstanceOf(ConnectException.class);
    testing.waitAndAssertTraces(trace -> {
      List<Consumer<SpanDataAssert>> assertions = new ArrayList<>();
      assertions.add(span ->
          span.hasName("GET")
              .hasKind(SpanKind.CLIENT)
              .hasNoParent()
              .hasStatusSatisfying(status -> status.hasCode(StatusCode.ERROR))
              .hasAttributesSatisfyingExactly(
                  equalTo(stringKey("camel.uri"), experimental(url)),
                  equalTo(HTTP_REQUEST_METHOD, "GET"),
                  equalTo(HTTP_RESPONSE_STATUS_CODE, null),
                  equalTo(URL_FULL, url)));
      if (nestedHttpClientSpans() != 0) {
        assertions.add(
            span -> span.hasName("GET").hasKind(SpanKind.CLIENT).hasParent(trace.getSpan(0)));
      }
      trace.hasSpansSatisfyingExactly(assertions);
    });
  }

  @Test
  void sensitiveQueryParametersAreRedacted() throws Exception {
    CamelContext clientContext = new DefaultCamelContext();
    clientContext.addRoutes(
        new RouteBuilder() {
          @Override
          public void configure() {
            from("direct:input").to("http://localhost:" + port + "/camelService?sig=secret");
          }
        });
    clientContext.start();
    try {
      clientContext.createProducerTemplate().sendBody("direct:input", "testContent");

      String url = "http://localhost:" + port + "/camelService?sig=REDACTED";
      testing.waitAndAssertTraces(trace -> {
        List<Consumer<SpanDataAssert>> assertions = new ArrayList<>();
        assertions.add(span -> span.hasName("input").hasKind(SpanKind.INTERNAL));
        assertions.add(
            span -> span.hasName("GET").hasKind(SpanKind.CLIENT).hasAttribute(URL_FULL, url));
        addNestedHttpClientSpan(
            assertions,
            "GET",
            url,
            "localhost",
            port,
            expectedMappedServiceName(),
            trace.getSpan(1));
        assertions.add(span -> span.hasName("GET /camelService").hasKind(SpanKind.SERVER));
        trace.hasSpansSatisfyingExactly(assertions);
      });
    } finally {
      clientContext.stop();
    }
  }

  @Test
  void userInfoIsRedacted() throws Exception {
    CamelContext clientContext = new DefaultCamelContext();
    clientContext.addRoutes(
        new RouteBuilder() {
          @Override
          public void configure() {
            from("direct:userInfoInput")
                .to("http://user:secret@localhost:" + port + "/camelService");
          }
        });
    clientContext.start();
    try {
      clientContext.createProducerTemplate().sendBody("direct:userInfoInput", "testContent");

      testing.waitAndAssertTraces(trace -> {
        List<Consumer<SpanDataAssert>> assertions = new ArrayList<>();
        assertions.add(span -> span.hasName("userInfoInput").hasKind(SpanKind.INTERNAL));
        assertions.add(span ->
            span.hasName("POST")
                .hasKind(SpanKind.CLIENT)
                .hasAttribute(
                    URL_FULL, "http://REDACTED:REDACTED@localhost:" + port + "/camelService"));
        // the http client library strips the user info before the nested http client
        // instrumentation sees the url
        addNestedHttpClientSpan(
            assertions,
            "POST",
            "http://localhost:" + port + "/camelService",
            "localhost",
            port,
            expectedMappedServiceName(),
            trace.getSpan(1));
        assertions.add(span -> span.hasName("POST /camelService").hasKind(SpanKind.SERVER));
        trace.hasSpansSatisfyingExactly(assertions);
      });
    } finally {
      clientContext.stop();
    }
  }
}
