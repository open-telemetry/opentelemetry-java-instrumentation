/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.testing;

import static java.util.Collections.singletonList;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SpanScopeNamesTest {
  private static final String MODULE_SCOPE = "io.opentelemetry.module";

  @Test
  void acceptsModuleAndExactSyntheticScope() {
    InstrumentationTestRunner.assertSpanScopeNames(
        singletonList(spansWithScopes("test", MODULE_SCOPE)), MODULE_SCOPE);
  }

  @ParameterizedTest
  @ValueSource(strings = {"io.opentelemetry.other", "test-other"})
  void rejectsUnexpectedScope(String scope) {
    List<SpanData> spans = spansWithScopes(MODULE_SCOPE, scope);

    assertThatThrownBy(() ->
            InstrumentationTestRunner.assertSpanScopeNames(singletonList(spans), MODULE_SCOPE))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("Instrumentation scope of span 'span 1'")
        .hasMessageContaining(MODULE_SCOPE)
        .hasMessageContaining(scope);
  }

  private static List<SpanData> spansWithScopes(String... scopes) {
    InMemorySpanExporter exporter = InMemorySpanExporter.create();
    try (SdkTracerProvider provider =
        SdkTracerProvider.builder()
            .addSpanProcessor(SimpleSpanProcessor.create(exporter))
            .build()) {
      for (int i = 0; i < scopes.length; i++) {
        provider.get(scopes[i]).spanBuilder("span " + i).startSpan().end();
      }
      return exporter.getFinishedSpanItems();
    }
  }
}
