/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.camel.v2_20;

import static io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingOperationType.PROCESS;
import static io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingOperationType.RECEIVE;
import static io.opentelemetry.instrumentation.api.incubator.semconv.messaging.internal.MessagingTelemetrySignal.CONSUMED_MESSAGES;
import static io.opentelemetry.instrumentation.api.incubator.semconv.messaging.internal.MessagingTelemetrySignal.PROCESS_DURATION;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.impl.InstrumentationUtil;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingOperationType;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.internal.MessagingTelemetrySignal;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.internal.MessagingTelemetryState;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.sdk.metrics.data.MetricData;
import java.util.stream.Stream;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.Route;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.impl.DefaultExchange;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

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

  @ParameterizedTest
  @MethodSource("signalsAlreadyPresent")
  void recordsOnlyAbsentMetric(
      MessagingOperationType operation,
      MessagingTelemetrySignal signal,
      String expectedMetric,
      boolean faulted) {
    Exchange exchange = new DefaultExchange(new DefaultCamelContext());
    if (faulted) {
      exchange.getOut().setFault(true);
    }
    Endpoint endpoint = mock(Endpoint.class);
    when(endpoint.getEndpointUri()).thenReturn("jms:queue:testQueue");
    Context parentContext = MessagingTelemetryState.add(Context.root(), operation, signal);
    SpanDecorator decorator = CamelSingletons.getSpanDecorator(endpoint);
    CamelRequest request =
        CamelRequest.create(
            decorator, exchange, endpoint, CamelDirection.INBOUND, SpanKind.CONSUMER);
    Route route = mock(Route.class);

    CamelProcessMetrics.start(route, parentContext, request);
    CamelProcessMetrics.end(route, exchange);

    testing.waitAndAssertMetrics(
        INSTRUMENTATION_NAME,
        expectedMetric,
        metrics ->
            metrics
                .singleElement()
                .satisfies(metric ->
                    assertThat(metric.getData().getPoints())
                        .singleElement()
                        .satisfies(point ->
                            assertThat(point.getAttributes().get(ERROR_TYPE))
                                .isEqualTo(faulted ? "_OTHER" : null))));
    assertThat(testing.metrics())
        .filteredOn(
            metric -> INSTRUMENTATION_NAME.equals(metric.getInstrumentationScopeInfo().getName()))
        .extracting(MetricData::getName)
        .containsExactly(expectedMetric);
  }

  private static Stream<Arguments> signalsAlreadyPresent() {
    return Stream.of(
        argumentSet(
            "consumed messages already present",
            RECEIVE,
            CONSUMED_MESSAGES,
            "messaging.process.duration",
            false),
        argumentSet(
            "process duration already present",
            PROCESS,
            PROCESS_DURATION,
            "messaging.client.consumed.messages",
            false),
        argumentSet(
            "consumed messages already present for faulted exchange",
            RECEIVE,
            CONSUMED_MESSAGES,
            "messaging.process.duration",
            true),
        argumentSet(
            "process duration already present for faulted exchange",
            PROCESS,
            PROCESS_DURATION,
            "messaging.client.consumed.messages",
            true));
  }
}
