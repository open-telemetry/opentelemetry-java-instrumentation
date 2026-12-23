/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.genai.internal;

import static io.opentelemetry.instrumentation.api.internal.SemconvExceptionSignal.emitExceptionAsLogs;
import static io.opentelemetry.instrumentation.api.internal.SemconvExceptionSignal.emitExceptionAsSpanEvents;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.ExceptionAttributes.EXCEPTION_MESSAGE;
import static io.opentelemetry.semconv.ExceptionAttributes.EXCEPTION_STACKTRACE;
import static io.opentelemetry.semconv.ExceptionAttributes.EXCEPTION_TYPE;
import static org.assertj.core.util.Throwables.getStackTrace;

import io.opentelemetry.api.logs.Severity;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.instrumenter.InstrumenterBuilder;
import io.opentelemetry.sdk.logs.data.LogRecordData;
import io.opentelemetry.sdk.testing.junit5.OpenTelemetryExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class GenAiExceptionEventExtractorsTest {

  @RegisterExtension
  static final OpenTelemetryExtension otelTesting = OpenTelemetryExtension.create();

  @Test
  void genAiClientOperationExceptionLog() {
    assertExceptionTelemetry(false, "gen_ai.client.operation.exception");
  }

  @Test
  void genAiClientInferenceExceptionLog() {
    assertExceptionTelemetry(true, "gen_ai.client.inference.exception");
  }

  private static void assertExceptionTelemetry(boolean inference, String eventName) {
    InstrumenterBuilder<String, String> builder =
        Instrumenter.builder(otelTesting.getOpenTelemetry(), "test", unused -> "span");
    if (inference) {
      GenAiExceptionEventExtractors.setGenAiClientInferenceExceptionEventExtractor(builder);
    } else {
      GenAiExceptionEventExtractors.setGenAiClientExceptionEventExtractor(builder);
    }
    Instrumenter<String, String> instrumenter = builder.buildInstrumenter();

    Context context = instrumenter.start(Context.root(), "request");
    IllegalStateException error = new IllegalStateException("test");
    instrumenter.end(context, "request", "response", error);

    assertThat(otelTesting.getSpans())
        .singleElement()
        .satisfies(span ->
            assertThat(span)
                .hasStatus(StatusData.error())
                .hasException(emitExceptionAsSpanEvents() ? error : null));
    List<LogRecordData> logs = otelTesting.getLogRecords();
    if (emitExceptionAsLogs()) {
      assertThat(logs).hasSize(1);
      assertThat(logs.get(0))
          .hasSeverity(Severity.WARN)
          .hasEventName(eventName)
          .hasSpanContext(Span.fromContext(context).getSpanContext())
          .hasAttributesSatisfyingExactly(
              equalTo(EXCEPTION_TYPE, "java.lang.IllegalStateException"),
              equalTo(EXCEPTION_MESSAGE, "test"),
              equalTo(EXCEPTION_STACKTRACE, getStackTrace(error)));
    } else {
      assertThat(logs).isEmpty();
    }
  }
}
