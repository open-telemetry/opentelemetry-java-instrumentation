/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.internal;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.sdk.testing.junit5.OpenTelemetryExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class InstrumenterContextTest {

  @RegisterExtension static final OpenTelemetryExtension testing = OpenTelemetryExtension.create();

  @Test
  void standaloneExtractionDoesNotLeaveCachedValuesAcrossStarts() {
    assertThat(cacheTemplate("first")).isEqualTo("first");

    Instrumenter<String, Void> instrumenter =
        Instrumenter.<String, Void>builder(OpenTelemetry.noop(), "test", request -> request)
            .buildInstrumenter();
    Context context = instrumenter.start(Context.root(), "scoped");
    instrumenter.end(context, "scoped", null, null);

    assertThat(cacheTemplate("second")).isEqualTo("second");
    assertThat(cacheTemplate("third")).isEqualTo("third");
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void nestedStartHasIndependentStateAndRestoresOuterState(boolean innerFails) {
    IllegalStateException failure = new IllegalStateException("inner start failed");
    Instrumenter<String, Void> inner =
        Instrumenter.<String, Void>builder(
                testing.getOpenTelemetry(), "test", InstrumenterContextTest::cacheTemplate)
            .addContextCustomizer((context, request, attributes) -> {
              assertThat(cacheTemplate("recomputed")).isEqualTo("inner");
              if (innerFails) {
                throw failure;
              }
              return context;
            })
            .buildInstrumenter();
    Instrumenter<String, Void> outer =
        Instrumenter.<String, Void>builder(
                testing.getOpenTelemetry(), "test", InstrumenterContextTest::cacheTemplate)
            .addAttributesExtractor(
                new AttributesExtractor<String, Void>() {
                  @Override
                  public void onStart(
                      AttributesBuilder attributes, Context parentContext, String request) {
                    if (innerFails) {
                      assertThatThrownBy(() -> inner.start(parentContext, "inner"))
                          .isSameAs(failure);
                    } else {
                      Context innerContext = inner.start(parentContext, "inner");
                      inner.end(innerContext, "inner", null, null);
                    }
                    attributes.put(stringKey("template"), cacheTemplate("recomputed"));
                  }

                  @Override
                  public void onEnd(
                      AttributesBuilder attributes,
                      Context context,
                      String request,
                      Void response,
                      Throwable error) {}
                })
            .buildInstrumenter();

    Context context = outer.start(Context.root(), "outer");
    outer.end(context, "outer", null, null);
    assertThat(cacheTemplate("after")).isEqualTo("after");

    if (innerFails) {
      testing
          .assertTraces()
          .hasTracesSatisfyingExactly(trace ->
              trace.hasSpansSatisfyingExactly(span ->
                  span.hasName("outer")
                      .hasAttributesSatisfyingExactly(equalTo(stringKey("template"), "outer"))));
    } else {
      testing
          .assertTraces()
          .hasTracesSatisfyingExactly(
              trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("inner")),
              trace ->
                  trace.hasSpansSatisfyingExactly(span ->
                      span.hasName("outer")
                          .hasAttributesSatisfyingExactly(
                              equalTo(stringKey("template"), "outer"))));
    }
  }

  private static String cacheTemplate(String value) {
    return InstrumenterContext.computeIfAbsent("template", unused -> value);
  }
}
