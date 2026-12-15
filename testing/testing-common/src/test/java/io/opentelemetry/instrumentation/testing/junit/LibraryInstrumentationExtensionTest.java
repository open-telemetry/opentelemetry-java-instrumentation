/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.testing.junit;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.api.trace.TracerBuilder;
import io.opentelemetry.sdk.testing.assertj.TraceAssert;
import java.util.function.Consumer;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

@ResourceLock("test.expectedInstrumentationScopeName")
class LibraryInstrumentationExtensionTest {

  private static final String SCOPE_PROPERTY = "test.expectedInstrumentationScopeName";
  private static final String MODULE_SCOPE = "io.opentelemetry.testing-common";
  private static final String ADDITIONAL_SCOPE = "io.opentelemetry.additional";

  static {
    // TODO: remove once test dependency on javaagent-tooling is removed
    System.setProperty("io.opentelemetry.context.contextStorageProvider", "default");
  }

  @RegisterExtension
  static final LibraryInstrumentationExtension testing = LibraryInstrumentationExtension.create();

  // repeated test verifies that the telemetry data is cleared between test runs
  @RepeatedTest(5)
  void shouldCollectTraces() {
    // when
    testing.runWithSpan(
        "parent",
        () -> {
          testing.runWithSpan("child", () -> {});
          return null;
        });

    // then
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            parentSpan -> parentSpan.hasName("parent"), childSpan -> childSpan.hasName("child")));
  }

  @Test
  void rejectsUnexpectedScopeByDefault() {
    testing
        .getOpenTelemetry()
        .getTracer("io.opentelemetry.other")
        .spanBuilder("other span")
        .startSpan()
        .end();

    assertThatThrownBy(() ->
            testing.waitAndAssertTracesWithoutScopeVersionVerification(
                trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("other span"))))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("Instrumentation scope of span 'other span'")
        .hasMessageContaining(MODULE_SCOPE);
  }

  @ParameterizedTest(name = "verify scope version: {0}")
  @ValueSource(booleans = {true, false})
  void rejectsUnexpectedModuleScope(boolean verifyScopeVersion) {
    String expectedScope = "io.opentelemetry.module";
    String actualScope = "io.opentelemetry.other";
    String previousValue = System.setProperty(SCOPE_PROPERTY, expectedScope);
    try {
      LibraryInstrumentationExtension optedIn =
          LibraryInstrumentationExtension.builder().useModuleScope().build();
      TracerBuilder tracer = optedIn.getOpenTelemetry().tracerBuilder(actualScope);
      if (verifyScopeVersion) {
        tracer.setInstrumentationVersion("1");
      }
      tracer.build().spanBuilder("other span").startSpan().end();

      Consumer<TraceAssert> assertion =
          trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("other span"));
      assertThatThrownBy(
              () -> {
                if (verifyScopeVersion) {
                  optedIn.waitAndAssertTraces(assertion);
                } else {
                  optedIn.waitAndAssertTracesWithoutScopeVersionVerification(assertion);
                }
              })
          .isInstanceOf(AssertionError.class)
          .hasMessageContaining("Instrumentation scope of span 'other span'")
          .hasMessageContaining("to be in:")
          .hasMessageContaining("\"" + expectedScope + "\"")
          .hasMessageContaining("\"" + actualScope + "\"");
    } finally {
      restoreScopeProperty(previousValue);
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {MODULE_SCOPE, ADDITIONAL_SCOPE})
  void allowsEitherModuleOrAdditionalScope(String scope) {
    InstrumentationExtension extension =
        LibraryInstrumentationExtension.builder()
            .allowAdditionalSpanScopes(ADDITIONAL_SCOPE)
            .build();
    extension
        .getOpenTelemetry()
        .tracerBuilder(scope)
        .setInstrumentationVersion("1")
        .build()
        .spanBuilder("allowed span")
        .startSpan()
        .end();

    extension.waitAndAssertTraces(
        trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("allowed span")));
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {" \t"})
  void moduleScopeRequiresGradleProperty(String value) {
    String previousValue =
        value == null
            ? System.clearProperty(SCOPE_PROPERTY)
            : System.setProperty(SCOPE_PROPERTY, value);
    try {
      assertThatThrownBy(AgentInstrumentationExtension::create)
          .isInstanceOf(IllegalStateException.class)
          .hasMessageContaining(SCOPE_PROPERTY);
      assertThatThrownBy(LibraryInstrumentationExtension::create)
          .isInstanceOf(IllegalStateException.class)
          .hasMessageContaining(SCOPE_PROPERTY);
    } finally {
      restoreScopeProperty(previousValue);
    }
  }

  private static void restoreScopeProperty(String previousValue) {
    if (previousValue == null) {
      System.clearProperty(SCOPE_PROPERTY);
    } else {
      System.setProperty(SCOPE_PROPERTY, previousValue);
    }
  }
}
