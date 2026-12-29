/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.genai.internal;

import io.opentelemetry.api.logs.Severity;
import io.opentelemetry.instrumentation.api.instrumenter.InstrumenterBuilder;
import io.opentelemetry.instrumentation.api.internal.Experimental;
import java.util.function.Predicate;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class GenAiExceptionEventExtractors {

  /**
   * Configures the GenAI client operation exception event name and severity. Only takes effect when
   * emitting exceptions as logs is enabled via the {@code otel.semconv.exception.signal.preview}
   * flag.
   */
  public static <REQUEST> void setGenAiClientExceptionEventExtractor(
      InstrumenterBuilder<REQUEST, ?> builder) {
    setGenAiClientInferenceExceptionEventExtractor(builder, request -> false);
  }

  /**
   * Configures the GenAI client inference exception event name and severity when exceptions are
   * emitted as logs.
   */
  public static <REQUEST> void setGenAiClientInferenceExceptionEventExtractor(
      InstrumenterBuilder<REQUEST, ?> builder) {
    setGenAiClientInferenceExceptionEventExtractor(builder, request -> true);
  }

  /**
   * Configures inference exception logs for matching requests and operation exception logs for
   * other requests.
   */
  public static <REQUEST> void setGenAiClientInferenceExceptionEventExtractor(
      InstrumenterBuilder<REQUEST, ?> builder, Predicate<? super REQUEST> isInference) {
    Experimental.setExceptionEventExtractor(
        builder,
        (logRecordBuilder, context, request) -> {
          logRecordBuilder.setEventName(
              isInference.test(request)
                  ? "gen_ai.client.inference.exception"
                  : "gen_ai.client.operation.exception");
          logRecordBuilder.setSeverity(Severity.WARN);
        });
  }

  /** Configures remote agent invocation exception logs when exceptions are emitted as logs. */
  public static <REQUEST> void setGenAiClientInvokeAgentExceptionEventExtractor(
      InstrumenterBuilder<REQUEST, ?> builder) {
    Experimental.setExceptionEventExtractor(
        builder,
        (logRecordBuilder, context, request) -> {
          logRecordBuilder.setEventName("gen_ai.client.invoke_agent.exception");
          logRecordBuilder.setSeverity(Severity.WARN);
        });
  }

  private GenAiExceptionEventExtractors() {}
}
