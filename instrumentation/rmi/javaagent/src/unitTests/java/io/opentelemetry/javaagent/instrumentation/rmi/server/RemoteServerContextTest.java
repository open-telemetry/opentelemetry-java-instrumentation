/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.rmi.server;

import static io.opentelemetry.javaagent.instrumentation.rmi.server.RmiServerSingletons.instrumenter;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.baggage.propagation.W3CBaggagePropagator;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.context.propagation.TextMapPropagator;
import io.opentelemetry.instrumentation.api.internal.InstrumenterUtil;
import io.opentelemetry.javaagent.bootstrap.CallDepth;
import io.opentelemetry.javaagent.bootstrap.rmi.ThreadLocalContext;
import io.opentelemetry.javaagent.instrumentation.rmi.context.ContextPayload;
import io.opentelemetry.javaagent.instrumentation.rmi.server.RemoteServerInstrumentation.PublicMethodAdvice.AdviceScope;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import java.lang.reflect.Method;
import java.rmi.Remote;
import java.rmi.RemoteException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RemoteServerContextTest {
  private static final ContextKey<String> LOCAL_VALUE = ContextKey.named("rmi-local-value");
  private static final InMemorySpanExporter exporter = InMemorySpanExporter.create();
  private static OpenTelemetrySdk openTelemetry;

  @BeforeAll
  static void setUp() {
    openTelemetry =
        OpenTelemetrySdk.builder()
            .setTracerProvider(
                SdkTracerProvider.builder()
                    .addSpanProcessor(SimpleSpanProcessor.create(exporter))
                    .build())
            .setPropagators(
                ContextPropagators.create(
                    TextMapPropagator.composite(
                        W3CTraceContextPropagator.getInstance(),
                        W3CBaggagePropagator.getInstance())))
            .build();
    GlobalOpenTelemetry.set(openTelemetry);
  }

  @AfterEach
  void reset() {
    assertThat(ThreadLocalContext.INSTANCE.getAndResetContextExtractor()).isNull();
    CallDepth callDepth = CallDepth.forClass(Remote.class);
    int depth = callDepth.getAndIncrement();
    callDepth.decrementAndGet();
    assertThat(depth).isZero();
    exporter.reset();
  }

  @AfterAll
  static void tearDown() {
    openTelemetry.close();
    GlobalOpenTelemetry.resetForTest();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void extractsAgainstOperationContext(boolean ambientSpan) throws NoSuchMethodException {
    Span remoteParent = openTelemetry.getTracer("test").spanBuilder("remote").startSpan();
    Span localParent = openTelemetry.getTracer("test").spanBuilder("local").startSpan();
    Context operationContext =
        Baggage.builder()
            .put("local-baggage", "retained")
            .build()
            .storeInContext(Context.root().with(LOCAL_VALUE, "operation"));
    if (ambientSpan) {
      operationContext = operationContext.with(localParent);
    }
    ContextPayload payload = ContextPayload.from(Context.root().with(remoteParent));
    try (Scope ignored = Context.root().with(LOCAL_VALUE, "dispatch").makeCurrent()) {
      ThreadLocalContext.INSTANCE.set(payload::extract);
    }

    try (Scope ignored = operationContext.makeCurrent()) {
      AdviceScope adviceScope = start();
      try {
        assertThat(Context.current().get(LOCAL_VALUE)).isEqualTo("operation");
        assertThat(Baggage.current().getEntryValue("local-baggage")).isEqualTo("retained");
      } finally {
        adviceScope.end(null);
      }
      assertThat(Context.current()).isSameAs(operationContext);
    } finally {
      remoteParent.end();
      localParent.end();
    }

    assertThat(exporter.getFinishedSpanItems())
        .filteredOn(span -> span.getKind() == SpanKind.SERVER)
        .singleElement()
        .satisfies(span ->
            assertThat(span)
                .hasTraceId(remoteParent.getSpanContext().getTraceId())
                .hasParentSpanId(remoteParent.getSpanContext().getSpanId()));
  }

  @Test
  void preservesSuppressionAndConsumesPayload() throws NoSuchMethodException {
    Span remoteParent = openTelemetry.getTracer("test").spanBuilder("remote").startSpan();
    ContextPayload payload = ContextPayload.from(Context.root().with(remoteParent));
    ThreadLocalContext.INSTANCE.set(payload::extract);
    Context suppressed =
        InstrumenterUtil.suppressSpan(instrumenter(), Context.current(), SpanKind.SERVER);
    try (Scope ignored = suppressed.makeCurrent()) {
      AdviceScope adviceScope = start();
      try {
        assertThat(Context.current()).isSameAs(suppressed);
      } finally {
        adviceScope.end(null);
      }
      assertThat(exporter.getFinishedSpanItems()).isEmpty();
    } finally {
      remoteParent.end();
    }
  }

  @Test
  void skipsLocalCallsWithoutPayload() throws NoSuchMethodException {
    Span localParent = openTelemetry.getTracer("test").spanBuilder("local").startSpan();
    try (Scope ignored = Context.current().with(localParent).makeCurrent()) {
      start().end(null);
      assertThat(exporter.getFinishedSpanItems()).isEmpty();
    } finally {
      localParent.end();
    }
  }

  @Test
  void skipsBaggageOnlyPayloadEvenWithAmbientRemoteSpan() throws NoSuchMethodException {
    Span ambientSpan =
        Span.wrap(
            SpanContext.createFromRemoteParent(
                "0123456789abcdef0123456789abcdef",
                "0123456789abcdef",
                TraceFlags.getSampled(),
                TraceState.getDefault()));
    ContextPayload payload =
        ContextPayload.from(
            Baggage.builder().put("propagated", "value").build().storeInContext(Context.root()));
    ThreadLocalContext.INSTANCE.set(payload::extract);
    try (Scope ignored = Context.root().with(ambientSpan).makeCurrent()) {
      start().end(null);
      assertThat(exporter.getFinishedSpanItems()).isEmpty();
    }
  }

  private static AdviceScope start() throws NoSuchMethodException {
    Method method = TestService.class.getMethod("call");
    return AdviceScope.start(CallDepth.forClass(Remote.class), TestService.class, method);
  }

  interface TestService extends Remote {
    void call() throws RemoteException;
  }
}
