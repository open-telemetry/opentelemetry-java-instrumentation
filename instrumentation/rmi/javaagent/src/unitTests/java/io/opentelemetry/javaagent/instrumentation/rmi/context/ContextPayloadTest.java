/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.rmi.context;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.impl.InstrumentationUtil;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.instrumentation.api.internal.SpanKey;
import io.opentelemetry.javaagent.bootstrap.rmi.ThreadLocalContext;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ContextPayloadTest {

  private static final ContextKey<String> CUSTOM_VALUE = ContextKey.named("test-custom-value");
  private static final SpanContext REMOTE_PARENT =
      SpanContext.createFromRemoteParent(
          "12345678901234567890123456789012",
          "1234567890123456",
          TraceFlags.getSampled(),
          TraceState.getDefault());

  @BeforeEach
  void setUp() {
    GlobalOpenTelemetry.resetForTest();
    GlobalOpenTelemetry.set(
        OpenTelemetry.propagating(
            ContextPropagators.create(W3CTraceContextPropagator.getInstance())));
  }

  @AfterEach
  void tearDown() {
    ThreadLocalContext.INSTANCE.set(null);
    GlobalOpenTelemetry.resetForTest();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void extractsAgainstReceivingOperationContext(boolean hasAmbientSpan) {
    ContextPayload payload = ContextPayload.from(Context.root().with(Span.wrap(REMOTE_PARENT)));
    try (Scope ignored = Context.root().with(CUSTOM_VALUE, "dispatcher").makeCurrent()) {
      ThreadLocalContext.INSTANCE.set(payload::extract);
    }

    Span ambientSpan =
        hasAmbientSpan
            ? Span.wrap(
                SpanContext.create(
                    "23456789012345678901234567890123",
                    "2345678901234567",
                    TraceFlags.getSampled(),
                    TraceState.getDefault()))
            : Span.getInvalid();
    Context operationContext =
        SpanKey.RPC_SERVER.storeInContext(
            Context.root().with(ambientSpan).with(CUSTOM_VALUE, "request"), ambientSpan);
    try (Scope ignored = operationContext.makeCurrent()) {
      InstrumentationUtil.suppressInstrumentation(() -> {
        Context receivingContext = Context.current();
        Context extracted = ThreadLocalContext.INSTANCE.getAndResetContext();

        assertThat(extracted).isNotNull();
        assertThat(extracted.get(CUSTOM_VALUE)).isEqualTo("request");
        assertThat(Span.fromContext(extracted).getSpanContext()).isEqualTo(REMOTE_PARENT);
        assertThat(SpanKey.RPC_SERVER.fromContextOrNull(extracted)).isSameAs(ambientSpan);
        assertThat(InstrumentationUtil.shouldSuppressInstrumentation(extracted)).isTrue();
        assertThat(Context.current()).isSameAs(receivingContext);
        assertThat(ThreadLocalContext.INSTANCE.getAndResetContext()).isNull();
      });
    }
  }

  @Test
  void missingCarrierParentDoesNotUseAmbientSpan() {
    ContextPayload payload = ContextPayload.from(Context.root());
    ThreadLocalContext.INSTANCE.set(payload::extract);

    try (Scope ignored = Span.wrap(REMOTE_PARENT).makeCurrent()) {
      assertThat(ThreadLocalContext.INSTANCE.getAndResetContext()).isNull();
    }
  }

  @Test
  void failedExtractionDoesNotLeakCarrier() {
    AtomicInteger attempts = new AtomicInteger();
    ThreadLocalContext.INSTANCE.set(context -> {
      attempts.incrementAndGet();
      throw new IllegalStateException("extraction failed");
    });

    assertThat(ThreadLocalContext.INSTANCE.getAndResetContext()).isNull();
    assertThat(ThreadLocalContext.INSTANCE.getAndResetContext()).isNull();
    assertThat(attempts).hasValue(1);
  }
}
