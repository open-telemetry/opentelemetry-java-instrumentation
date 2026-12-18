/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.camel.v2_20;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.instrumentation.testing.util.TestServerServiceMapping.expectedMappedServiceName;
import static io.opentelemetry.javaagent.instrumentation.camel.v2_20.ExperimentalTest.experimental;
import static io.opentelemetry.javaagent.instrumentation.camel.v2_20.SuppressionTest.nestedHttpClientSpans;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PROTOCOL_VERSION;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.UrlAttributes.URL_FULL;
import static io.opentelemetry.semconv.incubating.ServerIncubatingAttributes.SERVER_SERVICE_NAME;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.instrumentation.test.utils.PortUtils;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.SpanDataAssert;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class HttpStatusCamelTest {

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @RegisterExtension static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  @ParameterizedTest
  @CsvSource({"200, UNSET, UNSET", "404, ERROR, UNSET", "500, ERROR, ERROR"})
  void responseStatus(int statusCode, StatusCode clientStatus, StatusCode serverStatus)
      throws Exception {
    int port = PortUtils.findOpenPort();
    String url = "http://localhost:" + port + "/status";
    CamelContext context = new DefaultCamelContext();
    cleanup.deferCleanup(context::stop);
    context.addRoutes(
        new RouteBuilder() {
          @Override
          public void configure() {
            from("undertow:" + url)
                .process(exchange -> {
                  exchange.getOut().setHeader(Exchange.HTTP_RESPONSE_CODE, statusCode);
                  exchange.getOut().setBody("response");
                });
          }
        });
    context.start();
    ProducerTemplate template = context.createProducerTemplate();
    cleanup.deferCleanup(template::stop);

    Exchange response =
        template.request(
            url + "?throwExceptionOnFailure=false",
            exchange -> exchange.getIn().setHeader(Exchange.HTTP_METHOD, "GET"));

    assertThat(response.isFailed()).isFalse();
    assertThat(response.getException()).isNull();
    assertThat(response.getOut().getHeader(Exchange.HTTP_RESPONSE_CODE)).isEqualTo(statusCode);
    testing.waitAndAssertTraces(trace -> {
      List<Consumer<SpanDataAssert>> assertions = new ArrayList<>();
      assertions.add(span ->
          span.hasName("GET")
              .hasKind(SpanKind.CLIENT)
              .hasNoParent()
              .hasStatusSatisfying(status -> status.hasCode(clientStatus))
              .hasAttributesSatisfyingExactly(
                  equalTo(
                      stringKey("camel.uri"), experimental(url + "?throwExceptionOnFailure=false")),
                  equalTo(HTTP_REQUEST_METHOD, "GET"),
                  equalTo(HTTP_RESPONSE_STATUS_CODE, statusCode),
                  equalTo(URL_FULL, url + "?throwExceptionOnFailure=false")));
      if (nestedHttpClientSpans() != 0) {
        assertions.add(span ->
            span.hasName("GET")
                .hasKind(SpanKind.CLIENT)
                .hasParent(trace.getSpan(0))
                .hasStatusSatisfying(status -> status.hasCode(clientStatus))
                .hasAttributesSatisfyingExactly(
                    equalTo(HTTP_REQUEST_METHOD, "GET"),
                    equalTo(HTTP_RESPONSE_STATUS_CODE, statusCode),
                    equalTo(ERROR_TYPE, statusCode >= 400 ? Integer.toString(statusCode) : null),
                    equalTo(NETWORK_PROTOCOL_VERSION, "1.1"),
                    equalTo(SERVER_SERVICE_NAME, expectedMappedServiceName()),
                    equalTo(SERVER_ADDRESS, "localhost"),
                    equalTo(SERVER_PORT, port),
                    equalTo(URL_FULL, url)));
      }
      assertions.add(span ->
          span.hasName("GET /status")
              .hasKind(SpanKind.SERVER)
              .hasParent(trace.getSpan(nestedHttpClientSpans()))
              .hasStatusSatisfying(status -> status.hasCode(serverStatus))
              .hasAttributesSatisfyingExactly(
                  equalTo(stringKey("camel.uri"), experimental(url)),
                  equalTo(HTTP_REQUEST_METHOD, "GET"),
                  equalTo(HTTP_RESPONSE_STATUS_CODE, statusCode),
                  equalTo(URL_FULL, url)));
      trace.hasSpansSatisfyingExactly(assertions);
    });
  }
}
