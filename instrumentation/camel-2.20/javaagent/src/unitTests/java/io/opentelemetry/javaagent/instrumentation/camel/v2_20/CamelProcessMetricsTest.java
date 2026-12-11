/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.camel.v2_20;

import static io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingOperationType.RECEIVE;
import static io.opentelemetry.instrumentation.api.incubator.semconv.messaging.internal.MessagingTelemetrySignal.CONSUMED_MESSAGES;
import static io.opentelemetry.javaagent.instrumentation.camel.v2_20.CamelMessageTelemetry.messageTelemetry;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.impl.InstrumentationUtil;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.sdk.metrics.data.MetricData;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.Route;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.impl.DefaultExchange;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class CamelProcessMetricsTest {

  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.camel-2.20";

  @RegisterExtension
  private static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @Test
  void explicitSuppressionDoesNotRecordFallbackMetrics() {
    Exchange exchange = new DefaultExchange(new DefaultCamelContext());
    Endpoint endpoint = mock(Endpoint.class);
    when(endpoint.getEndpointUri()).thenReturn("jms:queue:testQueue");
    Route route = mock(Route.class);
    when(route.getEndpoint()).thenReturn(endpoint);

    CamelRoutePolicy policy = new CamelRoutePolicy();
    InstrumentationUtil.suppressInstrumentation(() -> policy.onExchangeBegin(route, exchange));
    policy.onExchangeDone(route, exchange);

    assertThat(testing.spans()).isEmpty();
    assertThat(testing.metrics())
        .filteredOn(
            metric -> INSTRUMENTATION_NAME.equals(metric.getInstrumentationScopeInfo().getName()))
        .isEmpty();
  }

  @Test
  void preservesConsumedMessagesMarkerFromInputMessage() {
    Exchange exchange = new DefaultExchange(new DefaultCamelContext());
    messageTelemetry().add(exchange.getIn(), RECEIVE, CONSUMED_MESSAGES);
    Endpoint endpoint = mock(Endpoint.class);
    when(endpoint.getEndpointUri()).thenReturn("jms:queue:testQueue");
    SpanDecorator decorator = CamelSingletons.getSpanDecorator(endpoint);
    CamelRequest request =
        CamelRequest.create(
            decorator, exchange, endpoint, CamelDirection.INBOUND, SpanKind.CONSUMER);
    Route route = mock(Route.class);

    CamelProcessMetrics.start(route, Context.root(), request);
    CamelProcessMetrics.end(route, exchange);

    assertThat(testing.metrics())
        .filteredOn(
            metric -> INSTRUMENTATION_NAME.equals(metric.getInstrumentationScopeInfo().getName()))
        .extracting(MetricData::getName)
        .containsExactly("messaging.process.duration");
  }
}
