/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.rmi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.baggage.propagation.W3CBaggagePropagator;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.TextMapPropagator;
import java.io.IOException;
import java.io.ObjectInput;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ContextPayloadTest {

  @ParameterizedTest
  @CsvSource({"traceparent,invalid", "baggage,key=value"})
  void payloadWithoutValidParentUsesAmbientSpanIfPresent(String key, String value)
      throws IOException {
    ObjectInput input = mock(ObjectInput.class);
    when(input.readInt()).thenReturn(1);
    when(input.readUTF()).thenReturn(key, value);
    ContextPayload payload = ContextPayload.read(input);
    assertThat(payload).isNotNull();
    Span ambientSpan =
        Span.wrap(
            SpanContext.create(
                "12345678901234567890123456789012",
                "1234567890123456",
                TraceFlags.getSampled(),
                TraceState.getDefault()));
    TextMapPropagator propagator =
        TextMapPropagator.composite(
            W3CTraceContextPropagator.getInstance(), W3CBaggagePropagator.getInstance());

    assertThat(payload.extractParentContext(Context.root().with(ambientSpan), propagator))
        .extracting(Span::fromContext)
        .isSameAs(ambientSpan);
    assertThat(payload.extractParentContext(Context.root(), propagator)).isNull();
  }
}
