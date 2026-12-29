/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.openai.core.ObjectMappers;
import com.openai.models.responses.Response;
import com.openai.models.responses.ResponseCreateParams;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.instrumentation.api.instrumenter.SpanStatusBuilder;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class ResponsesAttributesGetterTest {

  private static final ResponseCreateRequest REQUEST =
      ResponseCreateRequest.create(
          ResponseCreateParams.builder().input("hello").model("test-model").build(),
          OpenAiServerAddress.EMPTY);

  private final ResponsesAttributesGetter getter = new ResponsesAttributesGetter();

  @ParameterizedTest
  @MethodSource("statusCases")
  void mapsStatusToFinishReason(String json, String finishReason) throws JsonProcessingException {
    assertThat(getter.getResponseFinishReasons(REQUEST, parse(json))).containsExactly(finishReason);
  }

  private static Stream<Arguments> statusCases() {
    return Stream.of(
        argumentSet("completed", "{\"status\":\"completed\"}", "stop"),
        argumentSet("failed", "{\"status\":\"failed\"}", "error"),
        argumentSet("cancelled", "{\"status\":\"cancelled\"}", "error"),
        argumentSet(
            "incomplete for output tokens",
            "{\"status\":\"incomplete\",\"incomplete_details\":{\"reason\":\"max_output_tokens\"}}",
            "length"),
        argumentSet(
            "incomplete for content filter",
            "{\"status\":\"incomplete\",\"incomplete_details\":{\"reason\":\"content_filter\"}}",
            "content_filter"),
        argumentSet(
            "incomplete without reason",
            "{\"status\":\"incomplete\",\"incomplete_details\":null}",
            "incomplete"));
  }

  @Test
  void omitsFinishReasonWhileInProgress() throws JsonProcessingException {
    assertThat(getter.getResponseFinishReasons(REQUEST, parse("{\"status\":\"in_progress\"}")))
        .isEmpty();
  }

  @Test
  void extractsDetailedTokenUsage() throws JsonProcessingException {
    OpenAiResponse response =
        parse(
            "{\"usage\":{\"input_tokens\":20,\"input_tokens_details\":{\"cached_tokens\":12},"
                + "\"output_tokens\":10,\"output_tokens_details\":{\"reasoning_tokens\":4},"
                + "\"total_tokens\":30}}");

    assertThat(getter.getUsageInputTokens(REQUEST, response)).isEqualTo(20L);
    assertThat(getter.getUsageCacheReadInputTokens(REQUEST, response)).isEqualTo(12L);
    assertThat(getter.getUsageOutputTokens(REQUEST, response)).isEqualTo(10L);
    assertThat(getter.getUsageReasoningOutputTokens(REQUEST, response)).isEqualTo(4L);
  }

  @Test
  void toleratesMissingFields() throws JsonProcessingException {
    // The typed accessors throw when a required field is missing; the getter must not.
    OpenAiResponse response = parse("{\"usage\":{\"total_tokens\":30}}");

    assertThat(getter.getResponseId(REQUEST, response)).isNull();
    assertThat(getter.getResponseModel(REQUEST, response)).isNull();
    assertThat(getter.getResponseFinishReasons(REQUEST, response)).isEmpty();
    assertThat(getter.getUsageInputTokens(REQUEST, response)).isNull();
    assertThat(getter.getUsageCacheReadInputTokens(REQUEST, response)).isNull();
    assertThat(getter.getUsageOutputTokens(REQUEST, response)).isNull();
    assertThat(getter.getUsageReasoningOutputTokens(REQUEST, response)).isNull();
  }

  @Test
  void toleratesMissingResponses() {
    for (OpenAiResponse response : new OpenAiResponse[] {null, OpenAiResponse.create(null)}) {
      assertThat(getter.getResponseId(REQUEST, response)).isNull();
      assertThat(getter.getResponseModel(REQUEST, response)).isNull();
      assertThat(getter.getResponseFinishReasons(REQUEST, response)).isEmpty();
      assertThat(getter.getUsageInputTokens(REQUEST, response)).isNull();
      assertThat(getter.getUsageCacheReadInputTokens(REQUEST, response)).isNull();
      assertThat(getter.getUsageOutputTokens(REQUEST, response)).isNull();
      assertThat(getter.getUsageReasoningOutputTokens(REQUEST, response)).isNull();
    }
  }

  @Test
  void exceptionWithoutResponseSetsErrorStatus() {
    SpanStatusBuilder statusBuilder = mock(SpanStatusBuilder.class);

    new ResponsesSpanStatusExtractor()
        .extract(statusBuilder, REQUEST, null, new IllegalStateException());
    verify(statusBuilder).setStatus(StatusCode.ERROR);
  }

  @ParameterizedTest
  @MethodSource("errorCases")
  void classifiesResponseErrors(String json, String expected) throws JsonProcessingException {
    assertThat(getter.getErrorType(REQUEST, parse(json), null)).isEqualTo(expected);
  }

  private static Stream<Arguments> errorCases() {
    return Stream.of(
        argumentSet(
            "known code",
            "{\"status\":\"failed\",\"error\":{\"code\":\"server_error\"}}",
            "server_error"),
        argumentSet(
            "unknown code",
            "{\"status\":\"failed\",\"error\":{\"code\":\"new_code\"}}",
            "new_code"),
        argumentSet("missing code", "{\"status\":\"failed\",\"error\":{}}", "_OTHER"),
        argumentSet("invalid code", "{\"status\":\"failed\",\"error\":{\"code\":42}}", "_OTHER"),
        argumentSet("missing error", "{\"status\":\"failed\"}", "_OTHER"),
        argumentSet(
            "not failed",
            "{\"status\":\"completed\",\"error\":{\"code\":\"server_error\"}}",
            null));
  }

  @Test
  void prioritizesExceptionThenResponseThenStreamError() throws JsonProcessingException {
    Response response =
        ObjectMappers.jsonMapper()
            .readValue(
                "{\"status\":\"failed\",\"error\":{\"code\":\"server_error\"}}", Response.class);
    OpenAiResponse result = OpenAiResponse.create(response, "stream_error");
    assertThat(result.getResponse()).isSameAs(response);
    assertThat(result.getErrorType()).isEqualTo("server_error");
    assertThat(getter.getErrorType(REQUEST, result, new IllegalStateException()))
        .isEqualTo(IllegalStateException.class.getName());
    assertThat(getter.getErrorType(REQUEST, result, null)).isEqualTo("server_error");
    assertThat(getter.getErrorType(REQUEST, OpenAiResponse.create(null, "stream_error"), null))
        .isEqualTo("stream_error");
    assertThat(getter.getErrorType(REQUEST, null, null)).isNull();
  }

  @Test
  void prioritizesFailedResponseWithoutCodeOverStreamError() throws JsonProcessingException {
    Response response =
        ObjectMappers.jsonMapper().readValue("{\"status\":\"failed\"}", Response.class);
    assertThat(OpenAiResponse.create(response, "stream_error").getErrorType()).isEqualTo("_OTHER");
  }

  @Test
  void usesStreamErrorForNonFailedResponse() throws JsonProcessingException {
    Response response =
        ObjectMappers.jsonMapper().readValue("{\"status\":\"completed\"}", Response.class);
    assertThat(OpenAiResponse.create(response, "stream_error").getErrorType())
        .isEqualTo("stream_error");
  }

  @Test
  void toleratesMalformedStatus() throws JsonProcessingException {
    Response response = ObjectMappers.jsonMapper().readValue("{\"status\":42}", Response.class);
    OpenAiResponse result = OpenAiResponse.create(response, "stream_error");

    assertThat(result.getResponse()).isSameAs(response);
    assertThat(result.getErrorType()).isEqualTo("stream_error");
    assertThat(getter.getResponseFinishReasons(REQUEST, result)).isEmpty();
    assertThat(OpenAiResponse.create(response).getErrorType()).isNull();
  }

  private static OpenAiResponse parse(String json) throws JsonProcessingException {
    return OpenAiResponse.create(ObjectMappers.jsonMapper().readValue(json, Response.class));
  }
}
