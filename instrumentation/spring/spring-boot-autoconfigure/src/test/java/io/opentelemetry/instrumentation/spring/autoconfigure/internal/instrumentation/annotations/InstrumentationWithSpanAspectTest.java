/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.autoconfigure.internal.instrumentation.annotations;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.api.trace.SpanKind.CLIENT;
import static io.opentelemetry.api.trace.SpanKind.INTERNAL;
import static io.opentelemetry.instrumentation.testing.util.TelemetryDataUtil.orderByRootSpanName;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.CodeAttributes.CODE_FUNCTION_NAME;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.annotations.SpanAttribute;
import io.opentelemetry.instrumentation.annotations.WithSpan;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.core.ParameterNameDiscoverer;

class InstrumentationWithSpanAspectTest {

  @RegisterExtension
  static final LibraryInstrumentationExtension testing = LibraryInstrumentationExtension.create();

  private InstrumentationWithSpanTester withSpanTester;
  private String unproxiedTesterSimpleClassName;
  private String unproxiedTesterClassName;

  WithSpanAspect newWithSpanAspect(
      OpenTelemetry openTelemetry, ParameterNameDiscoverer parameterNameDiscoverer) {
    return new InstrumentationWithSpanAspect(openTelemetry, parameterNameDiscoverer);
  }

  @BeforeEach
  void setup() {
    InstrumentationWithSpanTester unproxiedTester = new InstrumentationWithSpanTester();
    unproxiedTesterSimpleClassName = unproxiedTester.getClass().getSimpleName();
    unproxiedTesterClassName = unproxiedTester.getClass().getName();

    AspectJProxyFactory factory = new AspectJProxyFactory();
    factory.setTarget(unproxiedTester);
    ParameterNameDiscoverer parameterNameDiscoverer =
        new ParameterNameDiscoverer() {
          @Override
          public String[] getParameterNames(Method method) {
            return new String[] {"discoveredName", null, "parameter", "nullAttribute", "notTraced"};
          }

          @Override
          public String[] getParameterNames(Constructor<?> constructor) {
            return null;
          }
        };

    WithSpanAspect aspect = newWithSpanAspect(testing.getOpenTelemetry(), parameterNameDiscoverer);
    factory.addAspect(aspect);

    withSpanTester = factory.getProxy();
  }

  @Test
  @DisplayName("when method is annotated with @WithSpan should wrap method execution in a Span")
  void withSpanWithDefaults() {
    // when
    testing.runWithSpan("parent", withSpanTester::testWithSpan);

    // then
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            parentSpan -> parentSpan.hasName("parent").hasKind(INTERNAL),
            span ->
                span.hasName(unproxiedTesterSimpleClassName + ".testWithSpan")
                    .hasKind(INTERNAL)
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(
                        equalTo(CODE_FUNCTION_NAME, unproxiedTesterClassName + ".testWithSpan"))));
  }

  @Test
  @DisplayName(
      "when @WithSpan value is set should wrap method execution in a Span with custom name")
  void withSpanName() {
    // when
    testing.runWithSpan("parent", () -> withSpanTester.testWithSpanWithValue());

    // then
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            parentSpan -> parentSpan.hasName("parent").hasKind(INTERNAL),
            span ->
                span.hasName("greatestSpanEver")
                    .hasKind(INTERNAL)
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(
                        equalTo(
                            CODE_FUNCTION_NAME,
                            unproxiedTesterClassName + ".testWithSpanWithValue"))));
  }

  @Test
  @DisplayName(
      "when method is annotated with @WithSpan AND an exception is thrown span should record the exception")
  void withSpanError() {
    assertThatThrownBy(() -> withSpanTester.testWithSpanWithException())
        .isInstanceOf(Exception.class);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName(unproxiedTesterSimpleClassName + ".testWithSpanWithException")
                .hasKind(INTERNAL)
                .hasStatus(StatusData.error())
                .hasAttributesSatisfyingExactly(
                    equalTo(
                        CODE_FUNCTION_NAME,
                        unproxiedTesterClassName + ".testWithSpanWithException"))));
  }

  @Test
  @DisplayName(
      "when method is annotated with @WithSpan(kind=CLIENT) should build span with the declared SpanKind")
  void withSpanKind() {
    // when
    testing.runWithSpan("parent", () -> withSpanTester.testWithClientSpan());

    // then
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            parentSpan -> parentSpan.hasName("parent").hasKind(INTERNAL),
            span ->
                span.hasName(unproxiedTesterSimpleClassName + ".testWithClientSpan")
                    .hasKind(CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(
                        equalTo(
                            CODE_FUNCTION_NAME,
                            unproxiedTesterClassName + ".testWithClientSpan"))));
  }

  @Test
  void withSpanAttributes() {
    // when
    testing.runWithSpan(
        "parent", () -> withSpanTester.withSpanAttributes("foo", "bar", "baz", null, "fizz"));

    // then
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            parentSpan -> parentSpan.hasName("parent").hasKind(INTERNAL),
            span ->
                span.hasName(unproxiedTesterSimpleClassName + ".withSpanAttributes")
                    .hasKind(INTERNAL)
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(
                        equalTo(
                            CODE_FUNCTION_NAME, unproxiedTesterClassName + ".withSpanAttributes"),
                        equalTo(stringKey("discoveredName"), "foo"),
                        equalTo(stringKey("implicitName"), "bar"),
                        equalTo(stringKey("explicitName"), "baz"))));
  }

  @Test
  @DisplayName(
      "when method is annotated with @WithSpan(inheritContext=false) should build span without parent")
  void withSpanWithoutParent() {
    // when
    testing.runWithSpan("parent", withSpanTester::testWithoutParentSpan);

    // then
    testing.waitAndAssertSortedTraces(
        orderByRootSpanName("parent", unproxiedTesterSimpleClassName + ".testWithoutParentSpan"),
        trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("parent").hasKind(INTERNAL)),
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName(unproxiedTesterSimpleClassName + ".testWithoutParentSpan")
                    .hasKind(INTERNAL)
                    .hasNoParent()
                    .hasAttributesSatisfyingExactly(
                        equalTo(
                            CODE_FUNCTION_NAME,
                            unproxiedTesterClassName + ".testWithoutParentSpan"))));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void cancellationPreservesOriginalFuture(boolean completionStage) {
    CompletableFuture<String> future = new CompletableFuture<>();
    AtomicReference<Throwable> cancellation = new AtomicReference<>();
    future.whenComplete((value, error) -> cancellation.set(error));

    CompletionStage<String> result =
        completionStage
            ? withSpanTester.testAsyncCompletionStage(future)
            : withSpanTester.testAsyncCompletableFuture(future);
    assertThat(result).isSameAs(future);
    assertThat(testing.spans()).isEmpty();
    assertThat(result.toCompletableFuture().cancel(true)).isTrue();
    assertThat(future).isCancelled();

    String methodName = completionStage ? "testAsyncCompletionStage" : "testAsyncCompletableFuture";
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName(unproxiedTesterSimpleClassName + "." + methodName)
                .hasKind(INTERNAL)
                .hasNoParent()
                .hasStatus(StatusData.error())
                .hasException(cancellation.get())
                .hasAttributesSatisfyingExactly(
                    equalTo(CODE_FUNCTION_NAME, unproxiedTesterClassName + "." + methodName))));
  }

  static class InstrumentationWithSpanTester {
    @WithSpan
    public String testWithSpan() {
      return "Span with name testWithSpan was created";
    }

    @WithSpan("greatestSpanEver")
    public String testWithSpanWithValue() {
      return "Span with name greatestSpanEver was created";
    }

    @WithSpan
    public String testWithSpanWithException() throws Exception {
      throw new Exception("Test @WithSpan With Exception");
    }

    @WithSpan(kind = CLIENT)
    public String testWithClientSpan() {
      return "Span with name testWithClientSpan and SpanKind.CLIENT was created";
    }

    @WithSpan
    public CompletionStage<String> testAsyncCompletionStage(CompletionStage<String> stage) {
      return stage;
    }

    @WithSpan
    public CompletableFuture<String> testAsyncCompletableFuture(CompletableFuture<String> stage) {
      return stage;
    }

    @WithSpan
    public String withSpanAttributes(
        @SpanAttribute String discoveredName,
        @SpanAttribute String implicitName,
        @SpanAttribute("explicitName") String parameter,
        @SpanAttribute("nullAttribute") String nullAttribute,
        String notTraced) {

      return "hello!";
    }

    @WithSpan(inheritContext = false)
    public String testWithoutParentSpan() {
      return "Span without parent span was created";
    }
  }

  @Nested
  @DisplayName("with a method annotated with @WithSpan returns CompletionStage")
  class WithCompletionStage {

    @Test
    @DisplayName("should end Span on complete")
    void onComplete() {
      CompletableFuture<String> future = new CompletableFuture<>();

      // when
      testing.runWithSpan("parent", () -> withSpanTester.testAsyncCompletionStage(future));

      // then
      testing.waitAndAssertTraces(trace ->
          trace
              .hasSize(1)
              .hasSpansSatisfyingExactly(span -> span.hasName("parent").hasKind(INTERNAL)));

      // when
      future.complete("DONE");

      // then
      testing.waitAndAssertTraces(trace ->
          trace.hasSpansSatisfyingExactly(
              parentSpan -> parentSpan.hasName("parent").hasKind(INTERNAL),
              span ->
                  span.hasName(unproxiedTesterSimpleClassName + ".testAsyncCompletionStage")
                      .hasKind(INTERNAL)
                      .hasParent(trace.getSpan(0))
                      .hasAttributesSatisfyingExactly(
                          equalTo(
                              CODE_FUNCTION_NAME,
                              unproxiedTesterClassName + ".testAsyncCompletionStage"))));
    }

    @Test
    @DisplayName("should end Span on completeException AND should record the exception")
    void onCompleteExceptionally() {
      CompletableFuture<String> future = new CompletableFuture<>();

      // when
      testing.runWithSpan("parent", () -> withSpanTester.testAsyncCompletionStage(future));

      // then
      testing.waitAndAssertTraces(trace ->
          trace
              .hasSize(1)
              .hasSpansSatisfyingExactly(span -> span.hasName("parent").hasKind(INTERNAL)));

      // when
      future.completeExceptionally(new Exception("Test @WithSpan With completeExceptionally"));

      // then
      testing.waitAndAssertTraces(trace ->
          trace.hasSpansSatisfyingExactly(
              parentSpan -> parentSpan.hasName("parent").hasKind(INTERNAL),
              span ->
                  span.hasName(unproxiedTesterSimpleClassName + ".testAsyncCompletionStage")
                      .hasKind(INTERNAL)
                      .hasStatus(StatusData.error())
                      .hasParent(trace.getSpan(0))
                      .hasAttributesSatisfyingExactly(
                          equalTo(
                              CODE_FUNCTION_NAME,
                              unproxiedTesterClassName + ".testAsyncCompletionStage"))));
    }

    @Test
    @DisplayName("should end Span on incompatible return value")
    void onIncompatibleReturnValue() {
      // when
      testing.runWithSpan("parent", () -> withSpanTester.testAsyncCompletionStage(null));

      // then
      testing.waitAndAssertTraces(trace ->
          trace.hasSpansSatisfyingExactly(
              parentSpan -> parentSpan.hasName("parent").hasKind(INTERNAL),
              span ->
                  span.hasName(unproxiedTesterSimpleClassName + ".testAsyncCompletionStage")
                      .hasKind(INTERNAL)
                      .hasParent(trace.getSpan(0))
                      .hasAttributesSatisfyingExactly(
                          equalTo(
                              CODE_FUNCTION_NAME,
                              unproxiedTesterClassName + ".testAsyncCompletionStage"))));
    }
  }

  @Nested
  @DisplayName("with a method annotated with @WithSpan returns CompletableFuture")
  class WithCompletableFuture {

    @Test
    @DisplayName("should end Span on complete")
    void onComplete() {
      CompletableFuture<String> future = new CompletableFuture<>();

      // when
      testing.runWithSpan("parent", () -> withSpanTester.testAsyncCompletableFuture(future));

      // then
      testing.waitAndAssertTraces(trace ->
          trace
              .hasSize(1)
              .hasSpansSatisfyingExactly(span -> span.hasName("parent").hasKind(INTERNAL)));

      // when
      future.complete("DONE");

      // then
      testing.waitAndAssertTraces(trace ->
          trace.hasSpansSatisfyingExactly(
              parentSpan -> parentSpan.hasName("parent").hasKind(INTERNAL),
              span ->
                  span.hasName(unproxiedTesterSimpleClassName + ".testAsyncCompletableFuture")
                      .hasKind(INTERNAL)
                      .hasParent(trace.getSpan(0))
                      .hasAttributesSatisfyingExactly(
                          equalTo(
                              CODE_FUNCTION_NAME,
                              unproxiedTesterClassName + ".testAsyncCompletableFuture"))));
    }

    @Test
    @DisplayName("should end Span on completeException AND should record the exception")
    void onCompleteExceptionally() {
      CompletableFuture<String> future = new CompletableFuture<>();

      // when
      testing.runWithSpan("parent", () -> withSpanTester.testAsyncCompletableFuture(future));

      // then
      testing.waitAndAssertTraces(trace ->
          trace
              .hasSize(1)
              .hasSpansSatisfyingExactly(span -> span.hasName("parent").hasKind(INTERNAL)));

      // when
      future.completeExceptionally(new Exception("Test @WithSpan With completeExceptionally"));

      // then
      testing.waitAndAssertTraces(trace ->
          trace.hasSpansSatisfyingExactly(
              parentSpan -> parentSpan.hasName("parent").hasKind(INTERNAL),
              span ->
                  span.hasName(unproxiedTesterSimpleClassName + ".testAsyncCompletableFuture")
                      .hasKind(INTERNAL)
                      .hasStatus(StatusData.error())
                      .hasParent(trace.getSpan(0))
                      .hasAttributesSatisfyingExactly(
                          equalTo(
                              CODE_FUNCTION_NAME,
                              unproxiedTesterClassName + ".testAsyncCompletableFuture"))));
    }

    @Test
    @DisplayName("should end the Span when already complete")
    void onCompletedFuture() {
      CompletableFuture<String> future = CompletableFuture.completedFuture("Done");

      // when
      testing.runWithSpan("parent", () -> withSpanTester.testAsyncCompletableFuture(future));

      // then
      testing.waitAndAssertTraces(trace ->
          trace.hasSpansSatisfyingExactly(
              parentSpan -> parentSpan.hasName("parent").hasKind(INTERNAL),
              span ->
                  span.hasName(unproxiedTesterSimpleClassName + ".testAsyncCompletableFuture")
                      .hasKind(INTERNAL)
                      .hasParent(trace.getSpan(0))
                      .hasAttributesSatisfyingExactly(
                          equalTo(
                              CODE_FUNCTION_NAME,
                              unproxiedTesterClassName + ".testAsyncCompletableFuture"))));
    }

    @Test
    @DisplayName("should end the Span when already failed")
    void onFailedFuture() {
      CompletableFuture<String> future = new CompletableFuture<>();
      future.completeExceptionally(new Exception("Test @WithSpan With completeExceptionally"));

      // when
      testing.runWithSpan("parent", () -> withSpanTester.testAsyncCompletableFuture(future));

      // then
      testing.waitAndAssertTraces(trace ->
          trace.hasSpansSatisfyingExactly(
              parentSpan -> parentSpan.hasName("parent").hasKind(INTERNAL),
              span ->
                  span.hasName(unproxiedTesterSimpleClassName + ".testAsyncCompletableFuture")
                      .hasKind(INTERNAL)
                      .hasStatus(StatusData.error())
                      .hasParent(trace.getSpan(0))
                      .hasAttributesSatisfyingExactly(
                          equalTo(
                              CODE_FUNCTION_NAME,
                              unproxiedTesterClassName + ".testAsyncCompletableFuture"))));
    }

    @Test
    @DisplayName("should end Span on incompatible return value")
    void onIncompatibleReturnValue() {
      // when
      testing.runWithSpan("parent", () -> withSpanTester.testAsyncCompletableFuture(null));

      // then
      testing.waitAndAssertTraces(trace ->
          trace.hasSpansSatisfyingExactly(
              parentSpan -> parentSpan.hasName("parent").hasKind(INTERNAL),
              span ->
                  span.hasName(unproxiedTesterSimpleClassName + ".testAsyncCompletableFuture")
                      .hasKind(INTERNAL)
                      .hasParent(trace.getSpan(0))
                      .hasAttributesSatisfyingExactly(
                          equalTo(
                              CODE_FUNCTION_NAME,
                              unproxiedTesterClassName + ".testAsyncCompletableFuture"))));
    }
  }
}
