/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.camel.v2_20.decorators;

import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD_ORIGINAL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.javaagent.instrumentation.camel.v2_20.CamelDirection;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.impl.DefaultExchange;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class HttpSpanDecoratorTest {

  @ParameterizedTest
  @CsvSource({"GET, GET,", "PURGE, _OTHER, PURGE", "_OTHER, _OTHER,"})
  void recordsOriginalMethodOnlyWhenNormalized(
      String method, String expectedMethod, String expectedOriginal) {
    Exchange exchange = new DefaultExchange(new DefaultCamelContext());
    exchange.getIn().setHeader(Exchange.HTTP_METHOD, method);
    Endpoint endpoint = mock(Endpoint.class);
    when(endpoint.getEndpointUri()).thenReturn("http://example.com");
    AttributesBuilder attributes = Attributes.builder();

    new HttpSpanDecorator().pre(attributes, exchange, endpoint, CamelDirection.OUTBOUND);

    Attributes extracted = attributes.build();
    assertThat(extracted.get(HTTP_REQUEST_METHOD)).isEqualTo(expectedMethod);
    assertThat(extracted.get(HTTP_REQUEST_METHOD_ORIGINAL)).isEqualTo(expectedOriginal);
  }
}
