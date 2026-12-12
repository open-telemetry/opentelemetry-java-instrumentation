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
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.sdk.common.InstrumentationScopeInfo;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.util.List;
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
  void checksEverySpanByItsKnownRole() {
    SpanScopeExpectation expectation =
        SpanScopeExpectation.builder()
            .useModuleScope()
            .allowAdditionalSpanScopes(PRODUCER)
            .useTestScopeForSpans(span ->
                span.getKind() == SpanKind.INTERNAL
                    && (span.getName().equals("parent") || span.getName().equals("consumer")))
            .build();
    SpanData parent = span("parent", SpanKind.INTERNAL, "test");
    SpanData producer = span("send", SpanKind.PRODUCER, PRODUCER);
    SpanData process = span("process", SpanKind.CONSUMER, MODULE);
    SpanData consumer = span("consumer", SpanKind.INTERNAL, "test");
    expectation.assertScopeNames(trace(parent, producer, process, consumer));

    SpanData wrongOwner = span("process", SpanKind.CONSUMER, "io.opentelemetry.other");
    assertThatThrownBy(() -> expectation.assertScopeNames(trace(parent, producer, wrongOwner)))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("expected: \"" + MODULE + "\"")
        .hasMessageContaining("but was: \"io.opentelemetry.other\"");

    SpanData impersonatingTest = span("process", SpanKind.CONSUMER, "test");
    assertThatThrownBy(
            () -> expectation.assertScopeNames(trace(parent, producer, impersonatingTest)))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("expected: \"" + MODULE + "\"")
        .hasMessageContaining("but was: \"test\"");
  }

  @Test
  void additionalScopesDoNotDetermineSpanOwnership() {
    SpanScopeExpectation expectation =
        SpanScopeExpectation.builder().useModuleScope().allowAdditionalSpanScopes(PRODUCER).build();
    List<SpanData> correct =
        asList(
            span("send", SpanKind.PRODUCER, PRODUCER), span("process", SpanKind.CONSUMER, MODULE));
    List<SpanData> swapped =
        asList(
            span("send", SpanKind.PRODUCER, MODULE), span("process", SpanKind.CONSUMER, PRODUCER));

    expectation.assertScopeNames(singletonList(correct));
    expectation.assertScopeNames(singletonList(swapped));
    assertRabbitOwners(correct);
    assertThatThrownBy(() -> assertRabbitOwners(swapped)).isInstanceOf(AssertionError.class);
  }

  @Test
  void testScopeCannotBeAddedAsAnAdditionalOwner() {
    assertThatThrownBy(
            () -> SpanScopeExpectation.builder().useModuleScope().allowAdditionalSpanScopes("test"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("identified by span role");
  }

  @Test
  void extensionBuildersRequireTheGradleScopeOnlyWhenOptedIn() {
    System.clearProperty(PROPERTY);
    AgentInstrumentationExtension.create();
    LibraryInstrumentationExtension.create();
    AgentInstrumentationExtension.builder().build();
    LibraryInstrumentationExtension.builder().build();

    assertThatThrownBy(() -> AgentInstrumentationExtension.builder().useModuleScope().build())
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining(PROPERTY);
    assertThatThrownBy(() -> LibraryInstrumentationExtension.builder().useModuleScope().build())
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining(PROPERTY);

    System.setProperty(PROPERTY, MODULE);
    assertThat(AgentInstrumentationExtension.builder().useModuleScope().build()).isNotNull();
    assertThat(LibraryInstrumentationExtension.builder().useModuleScope().build()).isNotNull();

    System.setProperty(PROPERTY, " \t");
    assertThatThrownBy(() -> AgentInstrumentationExtension.builder().useModuleScope().build())
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining(PROPERTY);
    assertThatThrownBy(() -> LibraryInstrumentationExtension.builder().useModuleScope().build())
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining(PROPERTY);
  }

  @Test
  @SuppressWarnings("MockitoDoSetup")
  void traceAssertionChecksScopeWithinTheRetry() {
    InstrumentationTestRunner runner =
        mock(
            InstrumentationTestRunner.class,
            withSettings().useConstructor(OpenTelemetry.noop()).defaultAnswer(CALLS_REAL_METHODS));
    SpanData span = span("process", SpanKind.CONSUMER, MODULE);
    when(span.getInstrumentationScopeInfo())
        .thenReturn(InstrumentationScopeInfo.builder(MODULE).setVersion("1").build());
    doReturn(trace(span)).when(runner).waitForTraces(1);
    runner.waitAndAssertTraces(
        SpanScopeExpectation.builder().useModuleScope().build(), unused -> {});

    when(span.getInstrumentationScopeInfo())
        .thenReturn(
            InstrumentationScopeInfo.builder("io.opentelemetry.other").setVersion("1").build());
    assertThatThrownBy(() ->
            runner.waitAndAssertTraces(
                SpanScopeExpectation.builder().useModuleScope().build(), unused -> {}))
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
      runner.waitAndAssertTraces(
          SpanScopeExpectation.builder().useModuleScope().build(), unused -> {});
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

  private static void assertRabbitOwners(List<SpanData> spans) {
    assertThat(spans.get(0).getInstrumentationScopeInfo().getName()).isEqualTo(PRODUCER);
    assertThat(spans.get(1).getInstrumentationScopeInfo().getName()).isEqualTo(MODULE);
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
