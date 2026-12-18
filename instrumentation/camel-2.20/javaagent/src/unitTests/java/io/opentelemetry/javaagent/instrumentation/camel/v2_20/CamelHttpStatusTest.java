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
  @CsvSource({
    "OUTBOUND, CLIENT, 500, ERROR",
    "INBOUND, SERVER, 500, ERROR",
    "OUTBOUND, CLIENT, 404, ERROR",
    "INBOUND, SERVER, 404, UNSET",
    "INBOUND, INTERNAL, 404, UNSET",
    "INBOUND, INTERNAL, 500, ERROR",
    "OUTBOUND, CLIENT, 200, UNSET",
    "OUTBOUND, CLIENT, , UNSET"
  })
  void responseStatus(
      CamelDirection direction, SpanKind kind, Integer statusCode, StatusCode expectedStatus) {
    Exchange exchange = new DefaultExchange(new DefaultCamelContext());
    CamelRequest request = request(exchange, direction, kind);
    Context context = instrumenter(request).start(Context.root(), request);
    if (statusCode != null) {
      exchange.getOut().setHeader(Exchange.HTTP_RESPONSE_CODE, statusCode);
    }

    instrumenter(request).end(context, request, null, null);

    assertThat(exchange.isFailed()).isFalse();
    assertThat(exchange.hasOut()).isEqualTo(statusCode != null);
    assertSpan(kind, expectedStatus, statusCode);
  }

  @ParameterizedTest
  @CsvSource({"true, ", "true, 200", "false, ", "false, 200"})
  void exceptionDoesNotInventOrReplaceResponseStatus(boolean exchangeFailure, Integer statusCode) {
    Exchange exchange = new DefaultExchange(new DefaultCamelContext());
    CamelRequest request = request(exchange, CamelDirection.OUTBOUND, SpanKind.CLIENT);
    Context context = instrumenter(request).start(Context.root(), request);
    IllegalStateException error = new IllegalStateException("failed");
    if (exchangeFailure) {
      exchange.setException(error);
    }
    if (statusCode != null) {
      exchange.getOut().setHeader(Exchange.HTTP_RESPONSE_CODE, statusCode);
    }

    instrumenter(request).end(context, request, null, exchangeFailure ? null : error);

    assertSpan(SpanKind.CLIENT, StatusCode.ERROR, statusCode);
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
