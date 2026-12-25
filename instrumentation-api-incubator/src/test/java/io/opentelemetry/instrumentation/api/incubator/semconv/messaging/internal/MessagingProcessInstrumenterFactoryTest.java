/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.messaging.internal;

import static java.util.Collections.emptyMap;
import static java.util.Collections.singletonMap;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.TextMapGetter;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.sdk.testing.junit5.OpenTelemetryExtension;
import io.opentelemetry.sdk.trace.data.LinkData;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class MessagingProcessInstrumenterFactoryTest {

  private static final SpanContext AMBIENT_PARENT =
      spanContext("11111111111111111111111111111111", "1111111111111111");
  private static final SpanContext PRODUCER =
      spanContext("22222222222222222222222222222222", "2222222222222222");

  private static final TextMapGetter<Map<String, String>> getter =
      new TextMapGetter<Map<String, String>>() {
        @Override
        public Iterable<String> keys(Map<String, String> carrier) {
          return carrier.keySet();
        }

        @Override
        public String get(Map<String, String> carrier, String key) {
          return carrier == null ? null : carrier.get(key);
        }
      };

  @RegisterExtension
  static final OpenTelemetryExtension otelTesting = OpenTelemetryExtension.create();

  @Test
  void usesProducerAsParentAndLinksIt() {
    Instrumenter<Map<String, String>, Void> instrumenter =
        MessagingProcessInstrumenterFactory.create(
            Instrumenter.<Map<String, String>, Void>builder(
                otelTesting.getOpenTelemetry(), "test", unused -> "process"),
            W3CTraceContextPropagator.getInstance(),
            getter);

    Map<String, String> carrier =
        singletonMap("traceparent", "00-22222222222222222222222222222222-2222222222222222-01");
    Context context = instrumenter.start(Context.root(), carrier);
    instrumenter.end(context, carrier, null, null);

    otelTesting
        .assertTraces()
        .hasTracesSatisfyingExactly(trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("process")
                    .hasKind(SpanKind.CONSUMER)
                    .hasTraceId(PRODUCER.getTraceId())
                    .hasParentSpanId(PRODUCER.getSpanId())
                    .hasLinks(LinkData.create(PRODUCER))));
  }

  @Test
  void linksCreationContextEvenWhenItIsTheAmbientParent() {
    SpanContext localProducer =
        SpanContext.create(
            PRODUCER.getTraceId(),
            PRODUCER.getSpanId(),
            PRODUCER.getTraceFlags(),
            PRODUCER.getTraceState());
    Instrumenter<Map<String, String>, Void> instrumenter =
        MessagingProcessInstrumenterFactory.create(
            Instrumenter.<Map<String, String>, Void>builder(
                otelTesting.getOpenTelemetry(), "test", unused -> "process"),
            W3CTraceContextPropagator.getInstance(),
            getter);

    Map<String, String> carrier =
        singletonMap("traceparent", "00-22222222222222222222222222222222-2222222222222222-01");
    Context context = instrumenter.start(Context.root().with(Span.wrap(localProducer)), carrier);
    instrumenter.end(context, carrier, null, null);

    otelTesting
        .assertTraces()
        .hasTracesSatisfyingExactly(trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("process")
                    .hasKind(SpanKind.CONSUMER)
                    .hasTraceId(PRODUCER.getTraceId())
                    .hasParentSpanId(PRODUCER.getSpanId())
                    .hasLinks(LinkData.create(PRODUCER))));
  }

  @Test
  void doesNotLinkWhenCarrierHasNoCreationContext() {
    Instrumenter<Map<String, String>, Void> instrumenter =
        MessagingProcessInstrumenterFactory.create(
            Instrumenter.<Map<String, String>, Void>builder(
                otelTesting.getOpenTelemetry(), "test", unused -> "process"),
            W3CTraceContextPropagator.getInstance(),
            getter);

    Map<String, String> carrier = emptyMap();
    Context context = instrumenter.start(Context.root().with(Span.wrap(AMBIENT_PARENT)), carrier);
    instrumenter.end(context, carrier, null, null);

    otelTesting
        .assertTraces()
        .hasTracesSatisfyingExactly(trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("process")
                    .hasKind(SpanKind.CONSUMER)
                    .hasTraceId(AMBIENT_PARENT.getTraceId())
                    .hasParentSpanId(AMBIENT_PARENT.getSpanId())
                    .hasLinks()));
  }

  @Test
  void usesAmbientParentAndLinksCreationContext() {
    Instrumenter<Map<String, String>, Void> instrumenter =
        MessagingProcessInstrumenterFactory.create(
            Instrumenter.<Map<String, String>, Void>builder(
                otelTesting.getOpenTelemetry(), "test", unused -> "process"),
            W3CTraceContextPropagator.getInstance(),
            getter);

    Map<String, String> carrier =
        singletonMap("traceparent", "00-22222222222222222222222222222222-2222222222222222-01");
    Context context = instrumenter.start(Context.root().with(Span.wrap(AMBIENT_PARENT)), carrier);
    instrumenter.end(context, carrier, null, null);

    otelTesting
        .assertTraces()
        .hasTracesSatisfyingExactly(trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("process")
                    .hasKind(SpanKind.CONSUMER)
                    .hasTraceId(AMBIENT_PARENT.getTraceId())
                    .hasParentSpanId(AMBIENT_PARENT.getSpanId())
                    .hasLinks(LinkData.create(PRODUCER))));
  }

  private static SpanContext spanContext(String traceId, String spanId) {
    return SpanContext.createFromRemoteParent(
        traceId, spanId, TraceFlags.getSampled(), TraceState.getDefault());
  }
}
