/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.thrift.v0_13.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.thrift.v0_13.ThriftRequest;
import io.opentelemetry.instrumentation.thrift.v0_13.ThriftResponse;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ClientCallContextTest {

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void nestedStartRestoresOuterState(boolean innerEnabled) {
    Instrumenter<ThriftRequest, ThriftResponse> innerInstrumenter =
        Instrumenter.<ThriftRequest, ThriftResponse>builder(
                OpenTelemetry.noop(), "test", request -> "inner")
            .setEnabled(innerEnabled)
            .buildInstrumenter();
    Instrumenter<ThriftRequest, ThriftResponse> outerInstrumenter =
        Instrumenter.<ThriftRequest, ThriftResponse>builder(
                OpenTelemetry.noop(),
                "test",
                request -> {
                  ClientCallContext outer = ClientCallContext.get();
                  assertThat(outer).isNotNull();
                  ClientCallContext inner =
                      ClientCallContext.start(
                          innerInstrumenter, "inner", ClientCallContextTest.class, null);
                  try {
                    assertThat(ClientCallContext.get()).isSameAs(inner).isNotSameAs(outer);
                  } finally {
                    inner.close();
                    inner.endSpan(null);
                  }
                  assertThat(ClientCallContext.get()).isSameAs(outer);
                  return "outer";
                })
            .buildInstrumenter();

    assertThat(ClientCallContext.get()).isNull();
    ClientCallContext outer =
        ClientCallContext.start(outerInstrumenter, "outer", ClientCallContextTest.class, null);
    try {
      assertThat(ClientCallContext.get()).isSameAs(outer);
    } finally {
      outer.close();
      outer.endSpan(null);
    }
    assertThat(ClientCallContext.get()).isNull();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void failedStartRestoresPreviousState(boolean hasOuter) {
    IllegalStateException failure = new IllegalStateException("start failed");
    Instrumenter<ThriftRequest, ThriftResponse> failingInstrumenter =
        Instrumenter.<ThriftRequest, ThriftResponse>builder(
                OpenTelemetry.noop(),
                "test",
                request -> {
                  assertThat(ClientCallContext.get()).isNotNull();
                  throw failure;
                })
            .buildInstrumenter();
    Instrumenter<ThriftRequest, ThriftResponse> outerInstrumenter =
        Instrumenter.<ThriftRequest, ThriftResponse>builder(
                OpenTelemetry.noop(), "test", request -> "outer")
            .buildInstrumenter();

    assertThat(ClientCallContext.get()).isNull();
    ClientCallContext outer =
        hasOuter
            ? ClientCallContext.start(
                outerInstrumenter, "outer", ClientCallContextTest.class, null)
            : null;
    try {
      assertThatThrownBy(
              () ->
                  ClientCallContext.start(
                      failingInstrumenter, "failed", ClientCallContextTest.class, null))
          .isSameAs(failure);
      assertThat(ClientCallContext.get()).isSameAs(outer);
    } finally {
      if (outer != null) {
        outer.close();
        outer.endSpan(null);
      }
    }
    assertThat(ClientCallContext.get()).isNull();
  }
}
