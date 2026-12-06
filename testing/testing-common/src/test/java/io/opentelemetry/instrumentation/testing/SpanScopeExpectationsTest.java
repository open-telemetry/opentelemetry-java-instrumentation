/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.testing;

import static java.util.Arrays.asList;
import static java.util.Collections.singletonList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.sdk.common.InstrumentationScopeInfo;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

@ResourceLock("test.expectedInstrumentationScopeName")
class SpanScopeExpectationsTest {
  private static final String PROPERTY = "test.expectedInstrumentationScopeName";
  private static final String MODULE = "io.opentelemetry.spring-rabbit-1.1";
  private static final String PRODUCER = "io.opentelemetry.rabbitmq-2.7";
  private final String previousValue = System.getProperty(PROPERTY);

  @BeforeEach
  void setProperty() {
    System.setProperty(PROPERTY, MODULE);
  }

  @AfterEach
  void restoreProperty() {
    if (previousValue == null) {
      System.clearProperty(PROPERTY);
    } else {
      System.setProperty(PROPERTY, previousValue);
    }
  }

  @Test
  void checksEachOwnerIndependently() {
    Function<SpanData, String> expected =
        InstrumentationTestRunner.moduleInstrumentationScopes(span -> {
          if (span.getKind() == SpanKind.PRODUCER) {
            return Optional.of(PRODUCER);
          }
          if (span.getKind() == SpanKind.INTERNAL && span.getName().equals("parent")) {
            return Optional.of("test");
          }
          return Optional.empty();
        });
    SpanData parent = span("parent", SpanKind.INTERNAL, "test");
    SpanData producer = span("send", SpanKind.PRODUCER, PRODUCER);
    SpanData consumer = span("process", SpanKind.CONSUMER, MODULE);
    InstrumentationTestRunner.assertScopeNames(trace(parent, producer, consumer), expected);

    SpanData wrongOwner = span("process", SpanKind.CONSUMER, "io.opentelemetry.other");
    assertThatThrownBy(() ->
            InstrumentationTestRunner.assertScopeNames(
                trace(parent, producer, wrongOwner), expected))
        .isInstanceOf(AssertionError.class);

    SpanData swappedProducer = span("send", SpanKind.PRODUCER, MODULE);
    SpanData swappedConsumer = span("process", SpanKind.CONSUMER, PRODUCER);
    assertThatThrownBy(() ->
            InstrumentationTestRunner.assertScopeNames(
                trace(parent, swappedProducer, swappedConsumer), expected))
        .isInstanceOf(AssertionError.class);
    assertThatThrownBy(() ->
            InstrumentationTestRunner.assertScopeNames(
                trace(parent, producer, swappedConsumer), expected))
        .isInstanceOf(AssertionError.class);

    SpanData impersonatingTest = span("process", SpanKind.CONSUMER, "test");
    assertThatThrownBy(() ->
            InstrumentationTestRunner.assertScopeNames(
                trace(parent, producer, impersonatingTest), expected))
        .isInstanceOf(AssertionError.class);
  }

  @Test
  @SuppressWarnings("MockitoDoSetup")
  void traceAssertionUsesScopeExpectations() {
    InstrumentationTestRunner runner =
        mock(
            InstrumentationTestRunner.class,
            withSettings().useConstructor(OpenTelemetry.noop()).defaultAnswer(CALLS_REAL_METHODS));
    SpanData span = span("process", SpanKind.CONSUMER, MODULE);
    when(span.getInstrumentationScopeInfo())
        .thenReturn(InstrumentationScopeInfo.builder(MODULE).setVersion("1").build());
    doReturn(trace(span)).when(runner).waitForTraces(1);
    runner.waitAndAssertTracesWithScopeNames(
        InstrumentationTestRunner.moduleInstrumentationScopes(unused -> Optional.empty()),
        unused -> {});
    when(span.getInstrumentationScopeInfo())
        .thenReturn(
            InstrumentationScopeInfo.builder("io.opentelemetry.other").setVersion("1").build());
    assertThatThrownBy(() ->
            runner.waitAndAssertTracesWithScopeNames(
                InstrumentationTestRunner.moduleInstrumentationScopes(unused -> Optional.empty()),
                unused -> {}))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("expected: \"" + MODULE + "\"")
        .hasMessageContaining("but was: \"io.opentelemetry.other\"");
  }

  @Test
  @ResourceLock("collectMetadata")
  @SuppressWarnings("MockitoDoSetup")
  void retriesBeforeCollectingMetadata() {
    InstrumentationTestRunner runner =
        mock(
            InstrumentationTestRunner.class,
            withSettings().useConstructor(OpenTelemetry.noop()).defaultAnswer(CALLS_REAL_METHODS));
    SpanData wrong = span("process", SpanKind.CONSUMER, "io.opentelemetry.other");
    when(wrong.getInstrumentationScopeInfo())
        .thenReturn(
            InstrumentationScopeInfo.builder("io.opentelemetry.other").setVersion("1").build());
    SpanData correct = span("process", SpanKind.CONSUMER, MODULE);
    InstrumentationScopeInfo scope =
        InstrumentationScopeInfo.builder(MODULE).setVersion("1").build();
    when(correct.getInstrumentationScopeInfo()).thenReturn(scope);
    doReturn(trace(wrong), trace(correct)).when(runner).waitForTraces(1);
    String previousMetadata = System.getProperty("collectMetadata");
    try {
      System.setProperty("collectMetadata", "true");
      runner.waitAndAssertTracesWithScopeNames(
          InstrumentationTestRunner.moduleInstrumentationScopes(unused -> Optional.empty()),
          unused -> {});
      assertThat(runner.tracesByScope).containsOnlyKeys(scope);
      assertThat(runner.instrumentationScopes).containsExactly(scope);
    } finally {
      if (previousMetadata == null) {
        System.clearProperty("collectMetadata");
      } else {
        System.setProperty("collectMetadata", previousMetadata);
      }
    }
  }

  private static List<List<SpanData>> trace(SpanData... spans) {
    return singletonList(asList(spans));
  }

  private static SpanData span(String name, SpanKind kind, String scope) {
    SpanData span = mock(SpanData.class);
    when(span.getName()).thenReturn(name);
    when(span.getKind()).thenReturn(kind);
    when(span.getInstrumentationScopeInfo()).thenReturn(InstrumentationScopeInfo.create(scope));
    when(span.getAttributes()).thenReturn(Attributes.empty());
    return span;
  }
}
