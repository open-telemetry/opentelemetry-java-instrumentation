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
import org.junit.jupiter.api.Test;

class HttpSpanDecoratorTest {

  @Test
  void omitsOriginalWhenMethodIsAlreadyOther() {
    Exchange exchange = new DefaultExchange(new DefaultCamelContext());
    exchange.getIn().setHeader(Exchange.HTTP_METHOD, "_OTHER");
    Endpoint endpoint = mock(Endpoint.class);
    when(endpoint.getEndpointUri()).thenReturn("http://example.com");
    AttributesBuilder attributes = Attributes.builder();

    new HttpSpanDecorator().pre(attributes, exchange, endpoint, CamelDirection.OUTBOUND);

    Attributes extracted = attributes.build();
    assertThat(extracted.get(HTTP_REQUEST_METHOD)).isEqualTo("_OTHER");
    assertThat(extracted.get(HTTP_REQUEST_METHOD_ORIGINAL)).isNull();
  }
}
