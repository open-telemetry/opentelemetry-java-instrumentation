/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.reactor.v3_1;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.instrumentation.reactor.v3_1.ContextPropagationOperator;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import reactor.util.context.ContextView;

class ContextPropagationOperatorContextViewInstrumentationTest {

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void storeAndGetContext() {
    reactor.util.context.Context reactorContext = reactor.util.context.Context.empty();
    testing.runWithSpan(
        "parent",
        () -> {
          reactor.util.context.Context newReactorContext =
              ContextPropagationOperator.storeOpenTelemetryContext(
                  reactorContext, Context.current());
          Context otelContext =
              ContextPropagationOperator.getOpenTelemetryContextFromContextView(
                  newReactorContext, null);
          assertThat(otelContext).isNotNull();
          Span.fromContext(otelContext).setAttribute("foo", "bar");
          Context otelContext2 =
              ContextPropagationOperator.getOpenTelemetryContext(newReactorContext, null);
          assertThat(otelContext2).isNotNull();
          Span.fromContext(otelContext2).setAttribute("foo2", "bar2");
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("parent")
                .hasKind(SpanKind.INTERNAL)
                .hasNoParent()
                .hasAttributesSatisfyingExactly(
                    equalTo(stringKey("foo"), "bar"), equalTo(stringKey("foo2"), "bar2"))));
  }

  @Test
  void getMissingContextWithNullFallback() {
    Context context =
        ContextPropagationOperator.getOpenTelemetryContextFromContextView(
            reactor.util.context.Context.empty(), null);

    assertThat(context).isNull();
  }

  @Test
  void getMissingContextWithExplicitFallback() {
    Context fallback = Context.root();
    Context context =
        ContextPropagationOperator.getOpenTelemetryContextFromContextView(
            reactor.util.context.Context.empty(), fallback);

    assertThat(context).isSameAs(fallback);
  }

  @Test
  void mergedNoCaptureContextViewPreservesMissingContextFallback() {
    reactor.util.context.Context stored =
        ContextPropagationOperator.storeOpenTelemetryContext(
            reactor.util.context.Context.empty(), Context.root());
    reactor.util.context.Context noCapture =
        ContextPropagationOperator.withoutSubscriptionContextCapture(
            reactor.util.context.Context.of("retained", "value"));
    ContextView reactorContext = stored.putAll(noCapture.readOnly()).readOnly();
    ContextKey<String> key = ContextKey.named("fallback");
    Context fallback = Context.root().with(key, "value");

    assertThat(
            ContextPropagationOperator.getOpenTelemetryContextFromContextView(reactorContext, null))
        .isNull();
    assertThat(
            ContextPropagationOperator.getOpenTelemetryContextFromContextView(
                reactorContext, fallback))
        .isSameAs(fallback);
    assertThat(reactorContext.<String>get("retained")).isEqualTo("value");
  }

  @Test
  void mergedExplicitContextOverridesNoCaptureContextView() {
    ContextKey<String> key = ContextKey.named("explicit");
    Context explicit = Context.root().with(key, "value");
    reactor.util.context.Context noCapture =
        ContextPropagationOperator.withoutSubscriptionContextCapture(
            reactor.util.context.Context.empty());
    reactor.util.context.Context stored =
        ContextPropagationOperator.storeOpenTelemetryContext(
            reactor.util.context.Context.empty(), explicit);
    ContextView reactorContext = noCapture.putAll(stored.readOnly()).readOnly();

    Context result =
        ContextPropagationOperator.getOpenTelemetryContextFromContextView(reactorContext, null);

    assertThat(result).isNotNull();
    assertThat(result.get(key)).isEqualTo("value");
    assertThat(Span.fromContext(result).getSpanContext().isValid()).isFalse();
  }
}
