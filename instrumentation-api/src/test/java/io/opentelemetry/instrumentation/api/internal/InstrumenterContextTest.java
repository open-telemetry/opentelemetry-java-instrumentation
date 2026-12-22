/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.internal;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class InstrumenterContextTest {

  @AfterEach
  void cleanUp() {
    InstrumenterContext.reset();
  }

  @Test
  void isolatesNestedStartAndRestoresEnclosingCache() {
    Instrumenter<String, Void> inner =
        Instrumenter.<String, Void>builder(
                OpenTelemetry.noop(),
                "test",
                request -> {
                  assertThat(InstrumenterContext.get()).isEmpty();
                  return InstrumenterContext.computeIfAbsent("name", unused -> request);
                })
            .buildInstrumenter();
    Instrumenter<String, Void> outer =
        Instrumenter.<String, Void>builder(
                OpenTelemetry.noop(),
                "test",
                request -> InstrumenterContext.computeIfAbsent("name", unused -> request))
            .addContextCustomizer((parentContext, request, attributes) -> {
              assertThat(InstrumenterContext.get()).containsEntry("name", "outer");
              Context innerContext = inner.start(parentContext, "inner");
              inner.end(innerContext, "inner", null, null);
              String name = InstrumenterContext.computeIfAbsent("name", unused -> "lost");
              assertThat(name).isEqualTo("outer");
              return parentContext;
            })
            .buildInstrumenter();

    Context context = outer.start(Context.root(), "outer");
    outer.end(context, "outer", null, null);

    assertThat(InstrumenterContext.get()).isEmpty();
  }
}
