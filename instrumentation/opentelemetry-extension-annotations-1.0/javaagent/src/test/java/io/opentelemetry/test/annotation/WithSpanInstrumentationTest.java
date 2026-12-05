/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.test.annotation;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.CodeAttributes.CODE_FUNCTION_NAME;
import static net.bytebuddy.matcher.ElementMatchers.named;

import io.opentelemetry.api.trace.SpanId;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.lang.reflect.Modifier;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicReference;
import net.bytebuddy.ByteBuddy;
import net.bytebuddy.ClassFileVersion;
import net.bytebuddy.asm.MemberAttributeExtension;
import net.bytebuddy.description.annotation.AnnotationDescription;
import net.bytebuddy.implementation.MethodDelegation;
import net.bytebuddy.implementation.bind.annotation.RuntimeType;
import net.bytebuddy.implementation.bind.annotation.This;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class WithSpanInstrumentationTest {

  @RegisterExtension
  private static final AgentInstrumentationExtension testing =
      AgentInstrumentationExtension.create();

  @Test
  void deriveAutomaticName() {
    new TracedWithSpan().otel();

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("TracedWithSpan.otel")
                .hasKind(SpanKind.INTERNAL)
                .hasNoParent()
                .hasAttributesSatisfyingExactly(
                    equalTo(CODE_FUNCTION_NAME, TracedWithSpan.class.getName() + ".otel"))));
  }

  @Test
  void manualName() {
    new TracedWithSpan().namedOtel();

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("manualName")
                .hasKind(SpanKind.INTERNAL)
                .hasNoParent()
                .hasAttributesSatisfyingExactly(
                    equalTo(CODE_FUNCTION_NAME, TracedWithSpan.class.getName() + ".namedOtel"))));
  }

  @Test
  void manualKind() {
    new TracedWithSpan().someKind();

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("TracedWithSpan.someKind")
                .hasKind(SpanKind.PRODUCER)
                .hasNoParent()
                .hasAttributesSatisfyingExactly(
                    equalTo(CODE_FUNCTION_NAME, TracedWithSpan.class.getName() + ".someKind"))));
  }

  @Test
  void multipleSpans() {
    new TracedWithSpan().server();

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span ->
                span.hasName("TracedWithSpan.server")
                    .hasKind(SpanKind.SERVER)
                    .hasNoParent()
                    .hasAttributesSatisfyingExactly(
                        equalTo(CODE_FUNCTION_NAME, TracedWithSpan.class.getName() + ".server")),
            span ->
                span.hasName("TracedWithSpan.otel")
                    .hasKind(SpanKind.INTERNAL)
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(
                        equalTo(CODE_FUNCTION_NAME, TracedWithSpan.class.getName() + ".otel"))));
  }

  @Test
  void excludedMethod() {
    new TracedWithSpan().ignored();

    assertThat(testing.spans()).isEmpty();
  }

  @Test
  void annotatedConstructorDoesNotCreateSpan() {
    new TracedWithSpan("unused");

    assertThat(testing.spans()).isEmpty();
  }

  @Test
  void completedCompletionStage() {
    CompletableFuture<String> future = CompletableFuture.completedFuture("Done");
    new TracedWithSpan().completionStage(future);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("TracedWithSpan.completionStage")
                .hasKind(SpanKind.INTERNAL)
                .hasNoParent()
                .hasAttributesSatisfyingExactly(
                    equalTo(
                        CODE_FUNCTION_NAME, TracedWithSpan.class.getName() + ".completionStage"))));
  }

  @Test
  void exceptionallyCompletedCompletionStage() {
    CompletableFuture<String> future = new CompletableFuture<>();
    Exception exception = new IllegalArgumentException("Boom");
    future.completeExceptionally(exception);
    new TracedWithSpan().completionStage(future);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("TracedWithSpan.completionStage")
                .hasKind(SpanKind.INTERNAL)
                .hasNoParent()
                .hasStatus(StatusData.error())
                .hasException(exception)
                .hasAttributesSatisfyingExactly(
                    equalTo(
                        CODE_FUNCTION_NAME, TracedWithSpan.class.getName() + ".completionStage"))));
  }

  @Test
  void nullCompletionStage() {
    new TracedWithSpan().completionStage(null);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("TracedWithSpan.completionStage")
                .hasKind(SpanKind.INTERNAL)
                .hasNoParent()
                .hasAttributesSatisfyingExactly(
                    equalTo(
                        CODE_FUNCTION_NAME, TracedWithSpan.class.getName() + ".completionStage"))));
  }

  @Test
  void completingCompletionStage() {
    CompletableFuture<String> future = new CompletableFuture<>();
    new TracedWithSpan().completionStage(future);

    assertThat(testing.spans()).isEmpty();

    future.complete("Done");

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("TracedWithSpan.completionStage")
                .hasKind(SpanKind.INTERNAL)
                .hasNoParent()
                .hasAttributesSatisfyingExactly(
                    equalTo(
                        CODE_FUNCTION_NAME, TracedWithSpan.class.getName() + ".completionStage"))));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void cancellationPreservesOriginalFuture(boolean completionStage) {
    CompletableFuture<String> future = new CompletableFuture<>();
    AtomicReference<Throwable> cancellation = new AtomicReference<>();
    future.whenComplete((value, error) -> cancellation.set(error));
    TracedWithSpan traced = new TracedWithSpan();

    CompletionStage<String> result =
        completionStage ? traced.completionStage(future) : traced.completableFuture(future);
    assertThat(result).isSameAs(future);
    assertThat(testing.spans()).isEmpty();
    assertThat(result.toCompletableFuture().cancel(true)).isTrue();
    assertThat(future).isCancelled();

    String methodName = completionStage ? "completionStage" : "completableFuture";
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("TracedWithSpan." + methodName)
                .hasKind(SpanKind.INTERNAL)
                .hasNoParent()
                .hasStatus(StatusData.error())
                .hasException(cancellation.get())
                .hasAttributesSatisfyingExactly(
                    equalTo(
                        CODE_FUNCTION_NAME, TracedWithSpan.class.getName() + "." + methodName))));
  }

  @Test
  void exceptionallyCompletingCompletionStage() {
    CompletableFuture<String> future = new CompletableFuture<>();
    new TracedWithSpan().completionStage(future);

    assertThat(testing.spans()).isEmpty();

    Exception exception = new IllegalArgumentException("Boom");
    future.completeExceptionally(exception);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("TracedWithSpan.completionStage")
                .hasKind(SpanKind.INTERNAL)
                .hasNoParent()
                .hasStatus(StatusData.error())
                .hasException(exception)
                .hasAttributesSatisfyingExactly(
                    equalTo(
                        CODE_FUNCTION_NAME, TracedWithSpan.class.getName() + ".completionStage"))));
  }

  @Test
  void completedCompletableFuture() {
    CompletableFuture<String> future = CompletableFuture.completedFuture("Done");
    new TracedWithSpan().completableFuture(future);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("TracedWithSpan.completableFuture")
                .hasKind(SpanKind.INTERNAL)
                .hasNoParent()
                .hasAttributesSatisfyingExactly(
                    equalTo(
                        CODE_FUNCTION_NAME,
                        TracedWithSpan.class.getName() + ".completableFuture"))));
  }

  @Test
  void exceptionallyCompletedCompletableFuture() {
    CompletableFuture<String> future = new CompletableFuture<>();
    Exception exception = new IllegalArgumentException("Boom");
    future.completeExceptionally(exception);
    new TracedWithSpan().completableFuture(future);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("TracedWithSpan.completableFuture")
                .hasKind(SpanKind.INTERNAL)
                .hasNoParent()
                .hasStatus(StatusData.error())
                .hasException(exception)
                .hasAttributesSatisfyingExactly(
                    equalTo(
                        CODE_FUNCTION_NAME,
                        TracedWithSpan.class.getName() + ".completableFuture"))));
  }

  @Test
  void nullCompletableFuture() {
    new TracedWithSpan().completableFuture(null);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("TracedWithSpan.completableFuture")
                .hasKind(SpanKind.INTERNAL)
                .hasNoParent()
                .hasAttributesSatisfyingExactly(
                    equalTo(
                        CODE_FUNCTION_NAME,
                        TracedWithSpan.class.getName() + ".completableFuture"))));
  }

  @Test
  void completingCompletableFuture() {
    CompletableFuture<String> future = new CompletableFuture<>();
    new TracedWithSpan().completableFuture(future);

    assertThat(testing.spans()).isEmpty();

    future.complete("Done");

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("TracedWithSpan.completableFuture")
                .hasKind(SpanKind.INTERNAL)
                .hasNoParent()
                .hasAttributesSatisfyingExactly(
                    equalTo(
                        CODE_FUNCTION_NAME,
                        TracedWithSpan.class.getName() + ".completableFuture"))));
  }

  @Test
  void exceptionallyCompletingCompletableFuture() {
    CompletableFuture<String> future = new CompletableFuture<>();
    new TracedWithSpan().completableFuture(future);

    assertThat(testing.spans()).isEmpty();

    Exception exception = new IllegalArgumentException("Boom");
    future.completeExceptionally(exception);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("TracedWithSpan.completableFuture")
                .hasKind(SpanKind.INTERNAL)
                .hasNoParent()
                .hasStatus(StatusData.error())
                .hasException(exception)
                .hasAttributesSatisfyingExactly(
                    equalTo(
                        CODE_FUNCTION_NAME,
                        TracedWithSpan.class.getName() + ".completableFuture"))));
  }

  @Test
  void captureAttributes() {
    new TracedWithSpan().withSpanAttributes("foo", "bar", null, "baz");

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("TracedWithSpan.withSpanAttributes")
                .hasKind(SpanKind.INTERNAL)
                .hasNoParent()
                .hasAttributesSatisfyingExactly(
                    equalTo(
                        CODE_FUNCTION_NAME, TracedWithSpan.class.getName() + ".withSpanAttributes"),
                    equalTo(stringKey("implicitName"), "foo"),
                    equalTo(stringKey("explicitName"), "bar"))));
  }

  // Needs to be public for ByteBuddy
  public static class Intercept {
    @RuntimeType
    public void intercept(@This Object o) {
      testing.runWithSpan("intercept", () -> {});
    }
  }

  @Test
  @SuppressWarnings("deprecation") // testing deprecated WithSpan annotation
  void java6Class() throws ReflectiveOperationException {
    /*
    class GeneratedJava6TestClass implements Runnable {
      @WithSpan
      public void run() {
        testing.runWithSpan("intercept", () -> {});
      }
    }
    */
    Class<?> generatedClass =
        new ByteBuddy(ClassFileVersion.JAVA_V6)
            .subclass(Object.class)
            .name("GeneratedJava6TestClass")
            .implement(Runnable.class)
            .defineMethod("run", void.class, Modifier.PUBLIC)
            .intercept(MethodDelegation.to(new Intercept()))
            .visit(
                new MemberAttributeExtension.ForMethod()
                    .annotateMethod(
                        AnnotationDescription.Builder.ofType(
                                io.opentelemetry.extension.annotations.WithSpan.class)
                            .build())
                    .on(named("run")))
            .make()
            .load(getClass().getClassLoader())
            .getLoaded();

    Runnable runnable = (Runnable) generatedClass.getConstructor().newInstance();
    runnable.run();

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span ->
                span.hasName("GeneratedJava6TestClass.run")
                    .hasKind(SpanKind.INTERNAL)
                    .hasParentSpanId(SpanId.getInvalid())
                    .hasAttributesSatisfyingExactly(
                        equalTo(CODE_FUNCTION_NAME, "GeneratedJava6TestClass.run")),
            span ->
                span.hasName("intercept")
                    .hasKind(SpanKind.INTERNAL)
                    .hasParentSpanId(trace.getSpan(0).getSpanId())
                    .hasTotalAttributeCount(0)));
  }
}
