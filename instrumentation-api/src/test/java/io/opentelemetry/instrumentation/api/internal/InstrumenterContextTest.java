/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class InstrumenterContextTest {

  @AfterEach
  void cleanUp() {
    InstrumenterContext.reset();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void isolatesNestedStartsAndRestoresEnclosingCache(boolean innerThrows) {
    IllegalStateException failure = new IllegalStateException("expected");
    Instrumenter<String, Void> inner =
        Instrumenter.<String, Void>builder(
                OpenTelemetry.noop(),
                "test",
                request -> {
                  assertThat(InstrumenterContext.get()).isEmpty();
                  String name = InstrumenterContext.computeIfAbsent("name", unused -> request);
                  if (innerThrows) {
                    throw failure;
                  }
                  return name;
                })
            .buildInstrumenter();
    Instrumenter<String, Void> outer =
        Instrumenter.<String, Void>builder(
                OpenTelemetry.noop(),
                "test",
                request -> InstrumenterContext.computeIfAbsent("name", unused -> request))
            .addContextCustomizer(
                (parentContext, request, attributes) -> {
                  Map<String, Object> enclosingCache = InstrumenterContext.get();
                  assertThat(enclosingCache).containsEntry("name", "outer");
                  if (innerThrows) {
                    assertThatThrownBy(() -> inner.start(parentContext, "inner")).isSameAs(failure);
                  } else {
                    Context innerContext = inner.start(parentContext, "inner");
                    inner.end(innerContext, "inner", null, null);
                  }
                  assertThat(InstrumenterContext.get()).isSameAs(enclosingCache);
                  assertThat(InstrumenterContext.<String>computeIfAbsent("name", unused -> "lost"))
                      .isEqualTo("outer");
                  return parentContext;
                })
            .buildInstrumenter();

    Context context = outer.start(Context.root(), "outer");
    outer.end(context, "outer", null, null);

    assertThat(InstrumenterContext.get()).isEmpty();
  }
}
