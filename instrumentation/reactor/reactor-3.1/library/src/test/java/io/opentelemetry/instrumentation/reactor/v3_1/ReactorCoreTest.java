/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.reactor.v3_1;

import static io.opentelemetry.api.common.AttributeKey.booleanKey;
import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.instrumentation.testing.util.TelemetryDataUtil.orderByRootSpanName;
import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static java.lang.invoke.MethodType.methodType;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.reactor.AbstractReactorCoreTest;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.reactivestreams.Publisher;
import reactor.core.Scannable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.FluxSink;
import reactor.core.publisher.Mono;
import reactor.core.publisher.UnicastProcessor;
import reactor.test.StepVerifier;

class ReactorCoreTest extends AbstractReactorCoreTest {

  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  private static final MethodHandle MONO_CONTEXT_WRITE_METHOD = getContextWriteMethod(Mono.class);

  private static final MethodHandle FLUX_CONTEXT_WRITE_METHOD = getContextWriteMethod(Flux.class);

  private static MethodHandle getContextWriteMethod(Class<?> type) {
    MethodHandles.Lookup lookup = MethodHandles.publicLookup();
    try {
      return lookup.findVirtual(type, "contextWrite", methodType(type, Function.class));
    } catch (ReflectiveOperationException ignored) {
      // ignore
    }
    try {
      return lookup.findVirtual(type, "subscriberContext", methodType(type, Function.class));
    } catch (ReflectiveOperationException e) {
      throw new RuntimeException(e);
    }
  }

  @SuppressWarnings("unchecked")
  private static <T> Flux<T> writeContext(
      Flux<T> source, reactor.util.context.Context reactorContext) {
    try {
      return (Flux<T>)
          FLUX_CONTEXT_WRITE_METHOD.invoke(
              source,
              (Function<reactor.util.context.Context, reactor.util.context.Context>)
                  ignored -> reactorContext);
    } catch (Throwable t) {
      throw new AssertionError(t);
    }
  }

  private final ContextPropagationOperator tracingOperator = ContextPropagationOperator.create();
  private final Tracer tracer = testing.getOpenTelemetry().getTracer("test");

  ReactorCoreTest() {
    super(testing);
  }

  @BeforeAll
  void setUp() {
    tracingOperator.registerOnEachOperator();
  }

  @AfterAll
  void tearDown() {
    tracingOperator.resetOnEachOperator();
  }

  @Test
  void monoInNonBlockingPublisherAssembly() {
    testing.runWithSpan(
        "parent",
        () ->
            monoSpan(
                    Mono.fromCallable(() -> {
                      Span.current().setAttribute("inner", "foo");
                      return 1;
                    }),
                    "inner")
                .block());

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasNoParent(),
            span ->
                span.hasName("inner")
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(equalTo(stringKey("inner"), "foo"))));
  }

  @Test
  @SuppressWarnings("unchecked")
  void fluxInNonBlockingPublisherAssembly() {
    Flux<Integer> source =
        Flux.defer(() -> {
          Span.current().setAttribute("inner", "foo");
          return Flux.just(5, 6);
        });
    testing.runWithSpan(
        "parent",
        () -> {
          Flux<Integer> interim =
              ContextPropagationOperator.ScalarPropagatingFlux.create(source)
                  .doOnEach(signal -> {
                    if (signal.isOnError()) {
                      // reactor 3.1 does not support getting context here yet
                      Span.current().setStatus(StatusCode.ERROR);
                      Span.current().end();
                    } else if (signal.isOnComplete()) {
                      Span.current().end();
                    }
                  });
          try {
            interim =
                (Flux<Integer>)
                    FLUX_CONTEXT_WRITE_METHOD.invoke(
                        interim,
                        (Function<reactor.util.context.Context, reactor.util.context.Context>)
                            ctx -> {
                              Context parent =
                                  ContextPropagationOperator.getOpenTelemetryContext(
                                      ctx, Context.current());

                              Span innerSpan =
                                  tracer.spanBuilder("inner").setParent(parent).startSpan();
                              return ContextPropagationOperator.storeOpenTelemetryContext(
                                  ctx, parent.with(innerSpan));
                            });
          } catch (Throwable t) {
            throw new AssertionError(t);
          }
          interim.collectList().block();
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasNoParent(),
            span ->
                span.hasName("inner")
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(equalTo(stringKey("inner"), "foo"))));
  }

  @Test
  void nestedNonBlocking() {
    int result =
        testing.runWithSpan(
            "parent",
            () ->
                Mono.defer(
                        () -> {
                          // earliest tested and latest version behave differently
                          // in latest dep test current span is "parent" not "middle"
                          if (!testLatestDeps()) {
                            Span.current().setAttribute("middle", "foo");
                          }
                          return Mono.fromCallable(
                                  () -> {
                                    Span.current().setAttribute("inner", "bar");
                                    return 1;
                                  })
                              .transform(publisher -> monoSpan(publisher, "inner"));
                        })
                    .transform(publisher -> monoSpan(publisher, "middle"))
                    .block());

    assertThat(result).isEqualTo(1);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasNoParent(),
            span ->
                span.hasName("middle")
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(
                        equalTo(stringKey("middle"), testLatestDeps() ? null : "foo")),
            span ->
                span.hasName("inner")
                    .hasParent(trace.getSpan(1))
                    .hasAttributesSatisfyingExactly(equalTo(stringKey("inner"), "bar"))));
  }

  @Test
  void noTracingBeforeRegistration() {
    tracingOperator.resetOnEachOperator();

    Integer result1 =
        Mono.fromCallable(
                () -> {
                  assertThat(Span.current().getSpanContext().isValid()).isFalse();
                  return 1;
                })
            .transform(mono -> {
              // NB: Because context propagation is disabled, this span is effectively leaked as
              // we cannot access it again to
              // end after processing.
              Span span = tracer.spanBuilder("before").startSpan();
              return ContextPropagationOperator.runWithContext(mono, Context.root().with(span))
                  .doOnEach(
                      unused -> assertThat(Span.current().getSpanContext().isValid()).isFalse());
            })
            .block();

    tracingOperator.registerOnEachOperator();
    Integer result2 =
        Mono.fromCallable(
                () -> {
                  assertThat(Span.current().getSpanContext().isValid()).isTrue();
                  return 2;
                })
            .transform(mono -> {
              Span span = tracer.spanBuilder("after").startSpan();
              return ContextPropagationOperator.runWithContext(mono, Context.root().with(span))
                  .doOnEach(signal -> {
                    assertThat(Span.current().getSpanContext().isValid()).isTrue();
                    if (signal.isOnComplete()) {
                      Span.current().end();
                    }
                  });
            })
            .block();

    assertThat(result1).isEqualTo(1);
    assertThat(result2).isEqualTo(2);

    testing.waitAndAssertTraces(
        trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("after").hasNoParent()));
  }

  @Test
  void monoParentsAccessible() {
    UnicastProcessor<String> source = UnicastProcessor.create();
    Mono<String> mono =
        ContextPropagationOperator.runWithContext(source.singleOrEmpty(), Context.root());

    source.onNext("foo");
    source.onComplete();

    assertThat(mono.block()).isEqualTo("foo");

    assertThat(((Scannable) mono).parents().filter(UnicastProcessor.class::isInstance).findFirst())
        .isPresent();
  }

  @Test
  void fluxParentsAccessible() {
    UnicastProcessor<String> source = UnicastProcessor.create();
    Flux<String> flux = ContextPropagationOperator.runWithContext(source, Context.root());

    source.onNext("foo");
    source.onComplete();

    assertThat(flux.collectList().block()).containsExactly("foo");

    assertThat(((Scannable) flux).parents().filter(UnicastProcessor.class::isInstance).findFirst())
        .isPresent();
  }

  @Test
  void fluxPassesDownstreamDemandToSource() {
    List<Long> requests = new CopyOnWriteArrayList<>();
    // hide() prevents fusion so that demand reaches the source as request() calls
    Flux<Integer> source = Flux.range(0, 100).hide().doOnRequest(requests::add);
    Flux<Integer> flux = ContextPropagationOperator.runWithContext(source, Context.root());

    StepVerifier.create(flux, 1).expectNext(0).thenCancel().verify();

    assertThat(requests).containsExactly(1L);
  }

  @Test
  void doesNotOverrideInnerCurrentSpans() {
    Flux<Object> publish =
        Flux.create(sink -> {
          for (int i = 0; i < 2; i++) {
            Span s = tracer.spanBuilder("inner").startSpan();
            try (Scope scope = s.makeCurrent()) {
              sink.next(i);
            } finally {
              s.end();
            }
          }
        });

    // as a result we'll have
    // 1. publish subscriber that creates inner spans
    // 2. tracing subscriber without current context - subscription was done outside any scope
    // 3. inner subscriber that will add onNext attribute to inner spans
    // I.e. tracing subscriber context (root) at subscription time will be different from inner in
    // onNext
    publish
        .take(2)
        .subscribe(
            n -> {
              assertThat(Span.current().getSpanContext().isValid()).isTrue();
              Span.current().setAttribute("onNext", true);
            },
            error -> fail(error.getMessage()));

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("inner")
                    .hasNoParent()
                    .hasAttributesSatisfyingExactly(equalTo(booleanKey("onNext"), true))),
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("inner")
                    .hasNoParent()
                    .hasAttributesSatisfyingExactly(equalTo(booleanKey("onNext"), true))));
  }

  @Test
  void doesNotOverrideInnerCurrentSpansAsync() {
    Flux<Object> publish =
        Flux.create(sink -> {
          Span s = tracer.spanBuilder("inner").startSpan();
          try (Scope scope = s.makeCurrent()) {
            sink.next(s);
          } finally {
            s.end();
          }
        });

    publish
        .take(1)
        .delayElements(Duration.ofMillis(1))
        .doOnNext(span -> {
          assertThat(Span.current().getSpanContext().isValid()).isTrue();
          assertThat(Span.current()).isSameAs(span);
        })
        .subscribe(
            span -> assertThat(Span.current()).isSameAs(span), error -> fail(error.getMessage()));

    testing.waitAndAssertTraces(
        trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("inner").hasNoParent()));
  }

  @Test
  void storedRootClearsSignalContextOnlyDuringCallback() {
    AtomicReference<FluxSink<String>> sink = new AtomicReference<>();
    Flux<String> publisher =
        writeContext(
            Flux.<String>create(sink::set)
                .doOnNext(unused -> testing.runWithSpan("stored-root-callback", () -> {})),
            ContextPropagationOperator.storeOpenTelemetryContext(
                reactor.util.context.Context.empty(), Context.root()));

    testing.runWithSpan(
        "subscription",
        () -> {
          publisher.subscribe();
        });
    testing.runWithSpan(
        "signal",
        () -> {
          sink.get().next("value");
          testing.runWithSpan("signal-after-next", () -> {});
          sink.get().complete();
          testing.runWithSpan("signal-after-complete", () -> {});
        });

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(span -> span.hasName("subscription").hasNoParent()),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("signal").hasNoParent(),
                span -> span.hasName("signal-after-next").hasParent(trace.getSpan(0)),
                span -> span.hasName("signal-after-complete").hasParent(trace.getSpan(0))),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("stored-root-callback").hasNoParent()));
  }

  @Test
  void withoutSubscriptionContextCapturePreservesSignalContext() {
    AtomicReference<FluxSink<String>> sink = new AtomicReference<>();
    Flux<String> publisher =
        writeContext(
            Flux.<String>create(sink::set)
                .doOnNext(unused -> testing.runWithSpan("no-capture-callback", () -> {})),
            ContextPropagationOperator.withoutSubscriptionContextCapture(
                reactor.util.context.Context.empty()));

    testing.runWithSpan(
        "subscription",
        () -> {
          publisher.subscribe();
        });
    testing.runWithSpan(
        "signal",
        () -> {
          sink.get().next("value");
          testing.runWithSpan("signal-after-next", () -> {});
          sink.get().complete();
          testing.runWithSpan("signal-after-complete", () -> {});
        });

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(span -> span.hasName("subscription").hasNoParent()),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("signal").hasNoParent(),
                span -> span.hasName("no-capture-callback").hasParent(trace.getSpan(0)),
                span -> span.hasName("signal-after-next").hasParent(trace.getSpan(0)),
                span -> span.hasName("signal-after-complete").hasParent(trace.getSpan(0))));
  }

  @Test
  @SuppressWarnings("unchecked")
  void doesNotOverrideInnerCurrentSpansWithThereIsOuterCurrent() {
    Flux<Object> publish =
        Flux.create(sink -> {
          for (int i = 0; i < 2; i++) {
            Span s = tracer.spanBuilder("inner").startSpan();
            try (Scope scope = s.makeCurrent()) {
              sink.next(i);
            } finally {
              s.end();
            }
          }
        });

    // as a result we'll have
    // 1. publish subscriber that creates inner spans
    // 2. tracing subscriber with outer context - it was active at subscription time
    // 3. inner subscriber that will add onNext attribute
    // I.e. tracing subscriber context at subscription time will be different from inner in onNext
    Span outer = tracer.spanBuilder("outer").startSpan();
    try (Scope scope = outer.makeCurrent()) {
      Flux<Object> interim =
          publish
              .take(2)
              .doOnNext(n -> {
                assertThat(Span.current().getSpanContext().isValid()).isTrue();
                Span.current().setAttribute("onNext", true);
              });
      try {
        interim =
            (Flux<Object>)
                FLUX_CONTEXT_WRITE_METHOD.invoke(
                    interim,
                    (Function<reactor.util.context.Context, reactor.util.context.Context>)
                        context -> {
                          // subscribers that know that their subscription can happen
                          // ahead of time and in the 'wrong' context, has to clean up 'wrong'
                          // context
                          return ContextPropagationOperator.withoutSubscriptionContextCapture(
                              context);
                        });
      } catch (Throwable t) {
        throw new AssertionError(t);
      }
      StepVerifier.create(interim).expectNextCount(2).verifyComplete();

      outer.end();
    }

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("outer").hasNoParent(),
            span ->
                span.hasName("inner")
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(equalTo(booleanKey("onNext"), true)),
            span ->
                span.hasName("inner")
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(equalTo(booleanKey("onNext"), true))));
  }

  @ParameterizedTest
  @ValueSource(strings = {"retry", "retryWhen"})
  void doesNotLeakContextOnRetry(String retryKind) {
    // retry calls subscribe again from onError where we have active context, check that this
    // context is not used as parent for retried operations
    AtomicBoolean beforeRetry = new AtomicBoolean(true);
    Flux<Integer> publish =
        Flux.create(sink -> {
          assertThat(Context.current().get(TEST_CONTEXT_KEY)).isEqualTo("test-context-value");
          for (int i = 0; i < 2; i++) {
            int index = i;
            testing.runWithSpan(
                "produce " + (beforeRetry.get() ? "before" : "after") + " retry " + i,
                () -> sink.next(index));
          }
        });

    Flux<Integer> flux =
        Flux.defer(() -> publish.delaySubscription(Duration.ofMillis(1)))
            .doOnNext(message -> testing.runWithSpan("process " + message, () -> {}))
            .handle((message, sink) -> {
              if (message == 1 && beforeRetry.compareAndSet(true, false)) {
                sink.error(new RuntimeException("Message has error"));
              } else {
                sink.next(message);
              }
            });

    switch (retryKind) {
      case "retry":
        flux = flux.retry();
        break;
      case "retryWhen":
        flux = retryWhen(flux, false);
        break;
      default:
        throw new IllegalStateException("Unsupported retry kind " + retryKind);
    }

    try (Scope ignored =
        Context.root().with(TEST_CONTEXT_KEY, "test-context-value").makeCurrent()) {
      flux.subscribe();
    }

    testing.waitAndAssertSortedTraces(
        orderByRootSpanName(
            "produce before retry 0",
            "produce before retry 1",
            "produce after retry 0",
            "produce after retry 1",
            "process 0",
            "process 1"),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("produce before retry 0").hasNoParent()),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("produce before retry 1").hasNoParent()),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("produce after retry 0").hasNoParent()),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("produce after retry 1").hasNoParent()),
        trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("process 0").hasNoParent()),
        trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("process 0").hasNoParent()),
        trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("process 1").hasNoParent()),
        trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("process 1").hasNoParent()));
  }

  @ParameterizedTest
  @CsvSource({"retry, false", "retry, true", "retryWhen, false", "retryWhen, true"})
  void retryTerminalErrorContext(String retryKind, boolean noCapture) {
    AtomicReference<FluxSink<Integer>> sink = new AtomicReference<>();
    AtomicReference<Context> errorContext = new AtomicReference<>();
    AtomicReference<Throwable> terminalError = new AtomicReference<>();
    AtomicInteger subscriptions = new AtomicInteger();
    Flux<Integer> source =
        Flux.create(currentSink -> {
          subscriptions.incrementAndGet();
          sink.set(currentSink);
        });
    Flux<Integer> retried = retryKind.equals("retry") ? source.retry(1) : retryWhen(source, true);
    reactor.util.context.Context reactorContext = reactor.util.context.Context.empty();
    if (noCapture) {
      reactorContext = ContextPropagationOperator.withoutSubscriptionContextCapture(reactorContext);
    }
    Flux<Integer> publisher =
        writeContext(
            retried.doOnError(error -> errorContext.set(Context.current())), reactorContext);
    Context subscriptionContext =
        noCapture ? Context.root().with(TEST_CONTEXT_KEY, "subscription") : Context.root();
    try (Scope ignored = subscriptionContext.makeCurrent()) {
      publisher.subscribe(value -> {}, terminalError::set);
    }

    Context signalContext = Context.root().with(TEST_CONTEXT_KEY, "signal");
    try (Scope ignored = signalContext.makeCurrent()) {
      sink.get().error(new IllegalStateException("first"));
      assertThat(Context.current()).isSameAs(signalContext);
      assertThat(subscriptions).hasValue(2);
      sink.get().error(new IllegalStateException("terminal"));
      assertThat(Context.current()).isSameAs(signalContext);
    }
    assertThat(terminalError.get()).isNotNull();
    assertThat(errorContext.get()).isSameAs(noCapture ? signalContext : Context.root());
  }

  @Test
  void retryWithParentSpan() {
    AtomicBoolean beforeRetry = new AtomicBoolean(true);
    Flux<Integer> publish =
        Flux.create(sink ->
            testing.runWithSpan(
                "produce " + (beforeRetry.get() ? "before" : "after") + " retry",
                () -> sink.next(0)));

    Flux<Object> flux =
        Flux.defer(() -> publish.delaySubscription(Duration.ofMillis(1)))
            .doOnNext(message -> testing.runWithSpan("process", () -> {}))
            .handle((message, sink) -> {
              if (beforeRetry.compareAndSet(true, false)) {
                sink.error(new RuntimeException("Message has error"));
              } else {
                sink.next(message);
              }
            })
            .retry();

    testing.runWithSpan("parent", () -> flux.subscribe());

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasNoParent(),
            span -> span.hasName("produce before retry").hasParent(trace.getSpan(0)),
            span -> span.hasName("process").hasParent(trace.getSpan(0)),
            span -> span.hasName("produce after retry").hasParent(trace.getSpan(0)),
            span -> span.hasName("process").hasParent(trace.getSpan(0))));
  }

  @SuppressWarnings("unchecked")
  private static <T> Flux<T> retryWhen(Flux<T> flux, boolean finite) {
    try {
      Method method = Flux.class.getMethod("retryWhen", Function.class);
      Function<Flux<Throwable>, ? extends Publisher<?>> function =
          finite
              ? err -> {
                AtomicInteger attempts = new AtomicInteger();
                return err.handle((error, sink) -> {
                  if (attempts.getAndIncrement() == 0) {
                    sink.next(-1);
                  } else {
                    sink.error(error);
                  }
                });
              }
              : err -> Flux.create(sink -> sink.next(-1));
      return (Flux<T>) method.invoke(flux, function);
    } catch (NoSuchMethodException ignored) {
      // ignore
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }

    try {
      Class<?> retryClass = Class.forName("reactor.util.retry.Retry");
      Method retryWhenMethod = Flux.class.getMethod("retryWhen", retryClass);
      Object retry =
          finite
              ? retryClass.getMethod("max", long.class).invoke(null, 1L)
              : retryClass.getMethod("indefinitely").invoke(null);
      return (Flux<T>) retryWhenMethod.invoke(flux, retry);
    } catch (ClassNotFoundException | NoSuchMethodException ignored) {
      // ignore
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
    throw new IllegalStateException("Could not find retryWhen method");
  }

  @SuppressWarnings("unchecked")
  private <T> Mono<T> monoSpan(Mono<T> mono, String spanName) {

    Mono<T> interim =
        ContextPropagationOperator.ScalarPropagatingMono.create(mono)
            .doOnEach(signal -> {
              if (signal.isOnError()) {
                // reactor 3.1 does not support getting context here yet
                Span.current().setStatus(StatusCode.ERROR);
                Span.current().end();
              } else if (signal.isOnComplete()) {
                Span.current().end();
              }
            });
    try {
      return (Mono<T>)
          MONO_CONTEXT_WRITE_METHOD.invoke(
              interim,
              (Function<reactor.util.context.Context, reactor.util.context.Context>)
                  ctx -> {
                    Context parent =
                        ContextPropagationOperator.getOpenTelemetryContext(ctx, Context.current());

                    Span innerSpan = tracer.spanBuilder(spanName).setParent(parent).startSpan();
                    return ContextPropagationOperator.storeOpenTelemetryContext(
                        ctx, parent.with(innerSpan));
                  });
    } catch (Throwable t) {
      throw new AssertionError(t);
    }
  }
}
