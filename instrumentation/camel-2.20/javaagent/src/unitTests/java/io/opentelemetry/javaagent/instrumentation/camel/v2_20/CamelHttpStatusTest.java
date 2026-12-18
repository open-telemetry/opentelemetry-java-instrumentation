/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.camel.v2_20;

import static io.opentelemetry.javaagent.instrumentation.camel.v2_20.CamelSingletons.instrumenter;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.UrlAttributes.URL_FULL;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.javaagent.instrumentation.camel.v2_20.decorators.HttpSpanDecorator;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.impl.DefaultExchange;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CamelHttpStatusTest {

  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @ParameterizedTest
  @CsvSource({"404, UNSET", "500, ERROR"})
  void inboundInternalSpanUsesServerRules(int statusCode, StatusCode expectedStatus) {
    Exchange exchange = new DefaultExchange(new DefaultCamelContext());
    CamelRequest request = request(exchange, CamelDirection.INBOUND, SpanKind.INTERNAL);
    Context context = instrumenter(request).start(Context.root(), request);
    exchange.getOut().setHeader(Exchange.HTTP_RESPONSE_CODE, statusCode);

    instrumenter(request).end(context, request, null, null);

    assertSpan(SpanKind.INTERNAL, expectedStatus, statusCode);
  }

  @ParameterizedTest
  @CsvSource({"false, UNSET", "true, ERROR"})
  void outboundRequestHeaderIsNotAResponse(boolean hasException, StatusCode expectedStatus) {
    Exchange exchange = new DefaultExchange(new DefaultCamelContext());
    exchange.getIn().setHeader(Exchange.HTTP_RESPONSE_CODE, 500);
    CamelRequest request = request(exchange, CamelDirection.OUTBOUND, SpanKind.CLIENT);
    Context context = instrumenter(request).start(Context.root(), request);
    ActiveContextManager.activate(context, request);
    if (hasException) {
      exchange.setException(new IllegalStateException("failed"));
    }

    ActiveContextManager.deactivate(exchange);

    assertThat(exchange.hasOut()).isFalse();
    assertSpan(SpanKind.CLIENT, expectedStatus, null);
  }

  private static CamelRequest request(Exchange exchange, CamelDirection direction, SpanKind kind) {
    Endpoint endpoint = mock(Endpoint.class);
    when(endpoint.getEndpointUri()).thenReturn("http://example.com/status");
    return CamelRequest.create(new HttpSpanDecorator(), exchange, endpoint, direction, kind);
  }

  private static void assertSpan(SpanKind kind, StatusCode status, Integer responseStatus) {
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName(kind == SpanKind.CLIENT ? "GET" : "GET /status")
                .hasKind(kind)
                .hasStatusSatisfying(spanStatus -> spanStatus.hasCode(status))
                .hasAttributesSatisfyingExactly(
                    equalTo(HTTP_REQUEST_METHOD, "GET"),
                    equalTo(URL_FULL, "http://example.com/status"),
                    equalTo(
                        HTTP_RESPONSE_STATUS_CODE,
                        responseStatus == null ? null : responseStatus.longValue()))));
  }
}
