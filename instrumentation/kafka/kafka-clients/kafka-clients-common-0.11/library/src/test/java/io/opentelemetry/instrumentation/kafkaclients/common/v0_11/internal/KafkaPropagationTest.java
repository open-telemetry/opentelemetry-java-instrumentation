/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.baggage.propagation.W3CBaggagePropagator;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.TextMapGetter;
import io.opentelemetry.context.propagation.TextMapPropagator;
import io.opentelemetry.context.propagation.TextMapSetter;
import java.util.Collection;
import org.junit.jupiter.api.Test;

class KafkaPropagationTest {

  @Test
  void detectsSpanContextPropagation() {
    assertThat(KafkaPropagation.propagatesSpanContext(W3CTraceContextPropagator.getInstance()))
        .isTrue();
    assertThat(KafkaPropagation.propagatesSpanContext(TextMapPropagator.noop())).isFalse();
    assertThat(KafkaPropagation.propagatesSpanContext(W3CBaggagePropagator.getInstance()))
        .isFalse();
  }

  @Test
  void handlesNullableCarrierInCustomPropagator() {
    TextMapPropagator delegate = W3CTraceContextPropagator.getInstance();
    TextMapPropagator propagator =
        new TextMapPropagator() {
          @Override
          public Collection<String> fields() {
            return delegate.fields();
          }

          @Override
          public <C> void inject(Context context, C carrier, TextMapSetter<C> setter) {
            setter.set(null, "traceparent", "ignored");
            delegate.inject(context, carrier, setter);
          }

          @Override
          public <C> Context extract(Context context, C carrier, TextMapGetter<C> getter) {
            return delegate.extract(context, carrier, getter);
          }
        };

    assertThat(KafkaPropagation.propagatesSpanContext(propagator)).isTrue();
  }
}
