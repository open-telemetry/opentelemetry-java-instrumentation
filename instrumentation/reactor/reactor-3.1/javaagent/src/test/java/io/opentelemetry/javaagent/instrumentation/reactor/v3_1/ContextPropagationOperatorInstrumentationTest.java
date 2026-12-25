/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.reactor.v3_1;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static java.lang.invoke.MethodType.methodType;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.reactor.v3_1.ContextPropagationOperator;
import io.opentelemetry.instrumentation.reactor.v3_1.TracingSubscriber;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import reactor.core.publisher.BaseSubscriber;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.MonoSink;
import reactor.core.publisher.Operators;
import reactor.test.StepVerifier;

class ContextPropagationOperatorInstrumentationTest {

  @RegisterExtension
  static final InstrumentationExtension testing =
      AgentInstrumentationExtension.builder()
          .allowAdditionalSpanScopes("io.opentelemetry.opentelemetry-extension-annotations-1.0")
          .build();

  private static final MethodHandle MONO_CONTEXT_WRITE_METHOD = getContextWriteMethod(Mono.class);
  private static final ContextKey<String> APPLICATION_KEY = ContextKey.named("application-value");

  private static MethodHandle getContextWriteMethod(Class<?> type) {
    MethodHandles.Lookup lookup = MethodHandles.publicLookup();
    try {
      return lookup.findVirtual(type, "contextWrite", methodType(type, Function.class));
    } catch (ReflectiveOperationException ignored) {
      // ignore
    }
    try {
      return lookup.findVirtual(type, "subscriberContext", methodType(type, Function.class));
    } catch (ReflectiveOperationException ignored) {
      // ignore
    }
    return null;
  }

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
              ContextPropagationOperator.getOpenTelemetryContext(newReactorContext, null);
          assertThat(otelContext).isNotNull();
          Span.fromContext(otelContext).setAttribute("foo", "bar");
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("parent")
                .hasKind(SpanKind.INTERNAL)
                .hasNoParent()
                .hasAttributesSatisfyingExactly(equalTo(stringKey("foo"), "bar"))));
  }

  @Test
  void missingContext() {
    testing.runWithSpan(
        "parent",
        () -> {
          assertThat(
                  ContextPropagationOperator.getOpenTelemetryContext(
                      reactor.util.context.Context.empty(), null))
              .isNull();
          Context otelContext =
              ContextPropagationOperator.getOpenTelemetryContext(
                  reactor.util.context.Context.empty(), Context.current());
          Span.fromContext(otelContext).setAttribute("foo", "bar");
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("parent")
                .hasKind(SpanKind.INTERNAL)
                .hasNoParent()
                .hasAttributesSatisfyingExactly(equalTo(stringKey("foo"), "bar"))));
  }

  @Test
  void withoutSubscriptionContextCaptureDoesNotCaptureAgentContext() throws Throwable {
    AtomicReference<MonoSink<String>> sink = new AtomicReference<>();
    Mono<String> source =
        Mono.<String>create(sink::set)
            .flatMap(value -> new ExtensionAnnotationsTracedWithSpan().mono(Mono.just(value)));
    Function<reactor.util.context.Context, reactor.util.context.Context> disableCapture =
        ContextPropagationOperator::withoutSubscriptionContextCapture;
    @SuppressWarnings("unchecked")
    Mono<String> publisher =
        (Mono<String>) MONO_CONTEXT_WRITE_METHOD.invoke(source, disableCapture);

    testing.runWithSpan("subscription", () -> publisher.subscribe());
    testing.runWithSpan("signal", () -> sink.get().success("value"));

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(span -> span.hasName("subscription").hasNoParent()),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("signal").hasNoParent(),
                span -> span.hasName("TracedWithSpan.mono").hasParent(trace.getSpan(0))));
  }

  @Test
  void storedRootClearsContextForUpstreamCallback() throws Throwable {
    AtomicReference<MonoSink<String>> sink = new AtomicReference<>();
    Mono<String> source =
        Mono.<String>create(sink::set)
            .doOnNext(value -> {
              assertThat(Context.current().get(APPLICATION_KEY)).isNull();
              assertThat(Baggage.current().getEntryValue("test")).isNull();
              testing.runWithSpan("callback", () -> {});
            });
    Function<reactor.util.context.Context, reactor.util.context.Context> storeRoot =
        context -> ContextPropagationOperator.storeOpenTelemetryContext(context, Context.root());
    @SuppressWarnings("unchecked")
    Mono<String> publisher = (Mono<String>) MONO_CONTEXT_WRITE_METHOD.invoke(source, storeRoot);

    testing.runWithSpan("subscription", () -> publisher.subscribe());
    testing.runWithSpan(
        "signal",
        () -> {
          Context signal =
              Baggage.builder()
                  .put("test", "baggage")
                  .build()
                  .storeInContext(Context.current().with(APPLICATION_KEY, "signal"));
          try (Scope ignored = signal.makeCurrent()) {
            sink.get().success("value");
            assertThat(Context.current().get(APPLICATION_KEY)).isEqualTo("signal");
            assertThat(Baggage.current().getEntryValue("test")).isEqualTo("baggage");
            testing.runWithSpan("after callback", () -> {});
          }
        });

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(span -> span.hasName("subscription").hasNoParent()),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("signal").hasNoParent(),
                span -> span.hasName("after callback").hasParent(trace.getSpan(0))),
        trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("callback").hasNoParent()));
  }

  @Test
  void mergedCaptureChoicesAreSharedWithApplicationTracingSubscriber() {
    Context subscription = Context.root().with(APPLICATION_KEY, "subscription");
    Context signal = Context.root().with(APPLICATION_KEY, "signal");
    Context explicit = Context.root().with(APPLICATION_KEY, "explicit");
    reactor.util.context.Context stored =
        ContextPropagationOperator.storeOpenTelemetryContext(
            reactor.util.context.Context.of("unrelated", "value"), explicit);
    reactor.util.context.Context noCapture =
        ContextPropagationOperator.withoutSubscriptionContextCapture(stored);

    reactor.util.context.Context optedOut = stored.putAll(noCapture);
    assertThat(optedOut.<String>get("unrelated")).isEqualTo("value");
    assertThat(ContextPropagationOperator.getOpenTelemetryContext(optedOut, null)).isNull();
    assertThat(ContextPropagationOperator.getOpenTelemetryContext(optedOut, subscription))
        .isSameAs(subscription);
    assertApplicationSubscriberContext(optedOut, subscription, signal, "signal");
    assertApplicationSubscriberContext(noCapture.putAll(stored), subscription, signal, "explicit");
  }

  private static void assertApplicationSubscriberContext(
      reactor.util.context.Context reactorContext,
      Context subscriptionContext,
      Context signalContext,
      String expectedValue) {
    AtomicReference<String> observed = new AtomicReference<>();
    BaseSubscriber<String> actual =
        new BaseSubscriber<String>() {
          @Override
          protected void hookOnNext(String value) {
            observed.set(Context.current().get(APPLICATION_KEY));
          }
        };
    TracingSubscriber<String> subscriber;
    try (Scope ignored = subscriptionContext.makeCurrent()) {
      subscriber = new TracingSubscriber<>(actual, reactorContext);
      subscriber.onSubscribe(Operators.emptySubscription());
    }
    try (Scope ignored = signalContext.makeCurrent()) {
      subscriber.onNext("value");
    }
    assertThat(observed).hasValue(expectedValue);
  }

  @Test
  void runMonoWithContextMakesItCurrent() {
    Mono<String> result =
        Mono.defer(() -> {
          Span span =
              testing.getOpenTelemetry().getTracer("test").spanBuilder("parent").startSpan();
          Mono<String> outer =
              Mono.defer(() -> new ExtensionAnnotationsTracedWithSpan().mono(Mono.just("Value")));
          return ContextPropagationOperator.runWithContext(outer, Context.current().with(span))
              .doFinally(unused -> span.end());
        });

    StepVerifier.create(result).expectNext("Value").verifyComplete();

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasKind(SpanKind.INTERNAL).hasNoParent(),
            span ->
                span.hasName("TracedWithSpan.mono")
                    .hasKind(SpanKind.INTERNAL)
                    .hasParent(trace.getSpan(0))));
  }

  @Test
  void runFluxWithContextMakesItCurrent() {
    Flux<String> result =
        Flux.defer(() -> {
          Span span =
              testing.getOpenTelemetry().getTracer("test").spanBuilder("parent").startSpan();
          Flux<String> outer =
              Flux.defer(() -> new ExtensionAnnotationsTracedWithSpan().flux(Flux.just("Value")));
          return ContextPropagationOperator.runWithContext(outer, Context.current().with(span))
              .doFinally(unused -> span.end());
        });

    StepVerifier.create(result).expectNext("Value").verifyComplete();

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasKind(SpanKind.INTERNAL).hasNoParent(),
            span ->
                span.hasName("TracedWithSpan.flux")
                    .hasKind(SpanKind.INTERNAL)
                    .hasParent(trace.getSpan(0))));
  }

  @Test
  void storeContextForcesItToBecomeCurrent() {
    Mono<String> result =
        Mono.defer(() -> {
          Span span =
              testing.getOpenTelemetry().getTracer("test").spanBuilder("parent").startSpan();

          Mono<String> interim =
              Mono.delay(Duration.ofMillis(1))
                  .flatMap(unused -> {
                    // usual trick to force this to run under new TracingSubscriber with
                    // context
                    // written in the next call
                    return new ExtensionAnnotationsTracedWithSpan().mono(Mono.just("Value"));
                  });
          try {
            interim =
                (Mono<String>)
                    MONO_CONTEXT_WRITE_METHOD.invoke(interim, new StoreOpenTelemetryContext(span));
          } catch (Throwable t) {
            throw new RuntimeException(t);
          }
          return interim.doFinally(unused -> span.end());
        });

    StepVerifier.create(result).expectNext("Value").verifyComplete();

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasKind(SpanKind.INTERNAL).hasNoParent(),
            span ->
                span.hasName("TracedWithSpan.mono")
                    .hasKind(SpanKind.INTERNAL)
                    .hasParent(trace.getSpan(0))));
  }

  private static class StoreOpenTelemetryContext
      implements Function<reactor.util.context.Context, reactor.util.context.Context> {

    private final Span span;

    private StoreOpenTelemetryContext(Span span) {
      this.span = span;
    }

    @Override
    public reactor.util.context.Context apply(reactor.util.context.Context context) {
      return ContextPropagationOperator.storeOpenTelemetryContext(
          context, Context.current().with(span));
    }
  }
}
