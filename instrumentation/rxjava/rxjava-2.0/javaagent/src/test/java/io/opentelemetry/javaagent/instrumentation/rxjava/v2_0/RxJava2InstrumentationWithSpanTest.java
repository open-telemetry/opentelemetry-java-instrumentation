/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.rxjava.v2_0;

import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.javaagent.instrumentation.rxjava.v2_0.instrumentationannotation.TracedWithSpan;
import org.junit.jupiter.api.extension.RegisterExtension;

class RxJava2InstrumentationWithSpanTest extends BaseRxJava2WithSpanTest {
  @RegisterExtension
  static final InstrumentationExtension testing =
      AgentInstrumentationExtension.builder()
          .allowAdditionalSpanScopes(
              "io.opentelemetry.opentelemetry-instrumentation-annotations-1.16")
          .build();

  @Override
  protected AbstractTracedWithSpan newTraced() {
    return new TracedWithSpan();
  }

  @Override
  protected InstrumentationExtension testing() {
    return testing;
  }
}
