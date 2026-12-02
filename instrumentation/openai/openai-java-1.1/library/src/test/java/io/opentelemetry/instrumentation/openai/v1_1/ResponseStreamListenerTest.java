/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import static io.opentelemetry.instrumentation.api.incubator.semconv.genai.internal.GenAiExceptionEventExtractors.setGenAiClientExceptionEventExtractor;
import static io.opentelemetry.instrumentation.api.internal.SemconvExceptionSignal.emitExceptionAsLogs;
import static io.opentelemetry.instrumentation.api.internal.SemconvExceptionSignal.emitExceptionAsSpanEvents;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_OPERATION_NAME;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_PROVIDER_NAME;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_REQUEST_MODEL;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_REQUEST_STREAM;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_RESPONSE_FINISH_REASONS;
import static java.util.Collections.singletonList;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.openai.core.ObjectMappers;
import com.openai.models.responses.Response;
import com.openai.models.responses.ResponseCreateParams;
import com.openai.models.responses.ResponseStreamEvent;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiAttributesExtractor;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.instrumenter.InstrumenterBuilder;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class ResponseStreamListenerTest {

  @RegisterExtension
  private static final LibraryInstrumentationExtension testing =
      LibraryInstrumentationExtension.create();

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {" ", "\t"})
  void fallsBackWhenCodeIsUnavailable(String code) throws JsonProcessingException {
    ResponseStreamListener listener = newListener();
    listener.onChunk(errorEvent(code));
    listener.endSpan(null);
    listener.endSpan(new IllegalStateException("already ended"));

    assertSpan("_OTHER", null);
    assertThat(testing.logRecords()).isEmpty();
  }

  @Test
  void throwableTakesPrecedenceOverTypedError() throws JsonProcessingException {
    ResponseStreamListener listener = newListener();
    listener.onChunk(errorEvent("server_error"));
    IllegalStateException error = new IllegalStateException("stream failed");
    listener.endSpan(error);
    listener.endSpan(null);

    assertSpan(IllegalStateException.class.getName(), error);
    if (emitExceptionAsLogs()) {
      testing.waitAndAssertLogRecords(log -> log.hasException(error));
    } else {
      assertThat(testing.logRecords()).isEmpty();
    }
  }

  @Test
  @SuppressWarnings("deprecation") // using deprecated semconv
  void throwableTakesPrecedenceOverFailedResponse() throws JsonProcessingException {
    ResponseStreamListener listener = newListener();
    listener.onChunk(
        ObjectMappers.jsonMapper()
            .readValue(
                "{\"type\":\"response.failed\",\"sequence_number\":1,"
                    + "\"response\":{\"status\":\"failed\","
                    + "\"error\":{\"code\":\"server_error\",\"message\":\"private\"}}}",
                ResponseStreamEvent.class));
    IllegalStateException error = new IllegalStateException("stream failed");
    listener.endSpan(error);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasStatus(StatusData.error())
                .hasException(emitExceptionAsSpanEvents() ? error : null)
                .hasAttributesSatisfyingExactly(
                    equalTo(ERROR_TYPE, IllegalStateException.class.getName()),
                    equalTo(GEN_AI_PROVIDER_NAME, "openai"),
                    equalTo(GEN_AI_OPERATION_NAME, "chat"),
                    equalTo(GEN_AI_REQUEST_MODEL, "test-model"),
                    equalTo(GEN_AI_REQUEST_STREAM, true),
                    equalTo(GEN_AI_RESPONSE_FINISH_REASONS, singletonList("error")))));
  }

  private static ResponseStreamListener newListener() {
    InstrumenterBuilder<ResponseCreateRequest, Response> builder =
        Instrumenter.<ResponseCreateRequest, Response>builder(
                testing.getOpenTelemetry(), "test", request -> "response")
            .addAttributesExtractor(
                GenAiAttributesExtractor.create(new ResponsesAttributesGetter()));
    setGenAiClientExceptionEventExtractor(builder);
    Instrumenter<ResponseCreateRequest, Response> instrumenter = builder.buildInstrumenter();
    ResponseCreateRequest request =
        ResponseCreateRequest.createStreaming(
            ResponseCreateParams.builder().model("test-model").input("hello").build());
    return new ResponseStreamListener(
        instrumenter.start(Context.root(), request), request, instrumenter);
  }

  private static ResponseStreamEvent errorEvent(String code) throws JsonProcessingException {
    String codeField =
        code == null ? "" : ",\"code\":" + ObjectMappers.jsonMapper().writeValueAsString(code);
    return ObjectMappers.jsonMapper()
        .readValue(
            "{\"type\":\"error\",\"sequence_number\":1,\"message\":\"private message\""
                + codeField
                + "}",
            ResponseStreamEvent.class);
  }

  @SuppressWarnings("deprecation") // using deprecated semconv
  private static void assertSpan(String errorType, Throwable error) {
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasStatus(StatusData.error())
                .hasException(emitExceptionAsSpanEvents() ? error : null)
                .hasAttributesSatisfyingExactly(
                    equalTo(ERROR_TYPE, errorType),
                    equalTo(GEN_AI_PROVIDER_NAME, "openai"),
                    equalTo(GEN_AI_OPERATION_NAME, "chat"),
                    equalTo(GEN_AI_REQUEST_MODEL, "test-model"),
                    equalTo(GEN_AI_REQUEST_STREAM, true))));
  }
}
