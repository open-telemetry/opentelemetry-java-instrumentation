/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.pekkohttp.v1_0.client;

import static java.util.Collections.singleton;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.context.propagation.TextMapGetter;
import io.opentelemetry.context.propagation.TextMapPropagator;
import io.opentelemetry.context.propagation.TextMapSetter;
import io.opentelemetry.javaagent.instrumentation.pekkohttp.v1_0.client.HttpExtClientInstrumentation.SingleRequestAdvice;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import java.util.Collection;
import org.apache.pekko.http.scaladsl.model.HttpRequest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class HttpExtClientAdviceTest {
  private static final TestPropagator propagator = new TestPropagator();

  @BeforeAll
  static void setUp() {
    GlobalOpenTelemetry.set(
        OpenTelemetrySdk.builder()
            .setTracerProvider(
                SdkTracerProvider.builder()
                    .addSpanProcessor(SimpleSpanProcessor.create(InMemorySpanExporter.create()))
                    .build())
            .setPropagators(ContextPropagators.create(propagator))
            .build());
  }

  @AfterAll
  static void tearDown() {
    GlobalOpenTelemetry.resetForTest();
  }

  @Test
  void injectsBeforeScopeAndRestoresOnExit() {
    HttpRequest request = request();
    Context parent = Context.current();
    Object[] enter = SingleRequestAdvice.methodEnter(request);
    try {
      assertThat(propagator.currentDuringInjection).isSameAs(parent);
      assertThat(propagator.injectedContext).isSameAs(Context.current()).isNotSameAs(parent);
      assertThat(Span.fromContext(propagator.injectedContext).getSpanContext().isValid()).isTrue();
      HttpRequest modified = (HttpRequest) enter[0];
      assertThat(modified).isNotSameAs(request);
      assertThat(modified.getHeader("x-test").get().value())
          .isEqualTo(Span.fromContext(propagator.injectedContext).getSpanContext().getSpanId());
      assertThat(request.getHeader("x-test")).isEmpty();

      Object[] skipped = SingleRequestAdvice.methodEnter(request);
      assertThat(skipped[0]).isSameAs(request);
      assertThat(skipped[1]).isNull();
      assertThat(skipped[2]).isNull();
    } finally {
      SingleRequestAdvice.methodExit((HttpRequest) enter[0], null, null, enter);
    }
    assertThat(Context.current()).isSameAs(parent);

    enter = SingleRequestAdvice.methodEnter(request);
    SingleRequestAdvice.methodExit(
        (HttpRequest) enter[0], null, new IllegalStateException("application failure"), enter);
    assertThat(Context.current()).isSameAs(parent);
  }

  @Test
  void injectionFailureDoesNotAcquireScope() {
    Context parent = Context.current();
    propagator.fail = true;
    try {
      assertThatThrownBy(() -> SingleRequestAdvice.methodEnter(request()))
          .isInstanceOf(IllegalStateException.class);
      assertThat(propagator.currentDuringInjection).isSameAs(parent);
      assertThat(Context.current()).isSameAs(parent);
    } finally {
      propagator.fail = false;
    }
  }

  private static HttpRequest request() {
    return (HttpRequest)
        org.apache.pekko.http.javadsl.model.HttpRequest.create("http://localhost/test");
  }

  private static class TestPropagator implements TextMapPropagator {
    private Context currentDuringInjection;
    private Context injectedContext;
    private boolean fail;

    @Override
    public Collection<String> fields() {
      return singleton("x-test");
    }

    @Override
    public <C> void inject(Context context, C carrier, TextMapSetter<C> setter) {
      currentDuringInjection = Context.current();
      injectedContext = context;
      if (fail) {
        throw new IllegalStateException("injection failure");
      }
      setter.set(carrier, "x-test", Span.fromContext(context).getSpanContext().getSpanId());
    }

    @Override
    public <C> Context extract(Context context, C carrier, TextMapGetter<C> getter) {
      return context;
    }
  }
}
