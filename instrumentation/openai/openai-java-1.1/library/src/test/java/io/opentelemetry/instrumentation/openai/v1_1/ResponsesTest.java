/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import static java.util.Collections.singletonList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.openai.client.OpenAIClient;
import com.openai.client.OpenAIClientAsync;
import com.openai.core.ObjectMappers;
import com.openai.core.http.StreamResponse;
import com.openai.models.responses.Response;
import com.openai.models.responses.ResponseCompletedEvent;
import com.openai.models.responses.ResponseCreateParams;
import com.openai.models.responses.ResponseStreamEvent;
import com.openai.services.async.ResponseServiceAsync;
import com.openai.services.blocking.ResponseService;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.SpanDataAssert;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ResponsesTest extends AbstractResponsesTest {

  @RegisterExtension
  private static final LibraryInstrumentationExtension testing =
      LibraryInstrumentationExtension.create();

  private static OpenAITelemetry telemetry;

  @BeforeAll
  static void setup() {
    telemetry =
        OpenAITelemetry.builder(testing.getOpenTelemetry()).setCaptureMessageContent(true).build();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void malformedStatusCompletesResponse(boolean async) throws JsonProcessingException {
    Response response = ObjectMappers.jsonMapper().readValue("{\"status\":42}", Response.class);
    ResponseCreateParams params =
        ResponseCreateParams.builder().input("hello").model("test").build();
    if (async) {
      OpenAIClientAsync client = mock(OpenAIClientAsync.class);
      ResponseServiceAsync service = mock(ResponseServiceAsync.class);
      when(client.responses()).thenReturn(service);
      when(service.create(any(ResponseCreateParams.class), any()))
          .thenReturn(CompletableFuture.completedFuture(response));
      assertThat(telemetry.instrument(client).responses().create(params).join()).isSameAs(response);
    } else {
      OpenAIClient client = mock(OpenAIClient.class);
      ResponseService service = mock(ResponseService.class);
      when(client.responses()).thenReturn(service);
      when(service.create(any(ResponseCreateParams.class), any())).thenReturn(response);
      assertThat(telemetry.instrument(client).responses().create(params)).isSameAs(response);
    }

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("chat test").hasStatus(StatusData.unset()).hasException(null)));
  }

  @Test
  void malformedStatusCompletesStream() throws JsonProcessingException {
    ResponseStreamEvent event =
        ResponseStreamEvent.ofCompleted(
            ObjectMappers.jsonMapper()
                .readValue(
                    "{\"type\":\"response.completed\",\"sequence_number\":0,\"response\":{\"status\":42}}",
                    ResponseCompletedEvent.class));
    StreamResponse<ResponseStreamEvent> delegate =
        new StreamResponse<ResponseStreamEvent>() {
          @Override
          public Stream<ResponseStreamEvent> stream() {
            return Stream.of(event);
          }

          @Override
          public void close() {}
        };
    OpenAIClient client = mock(OpenAIClient.class);
    ResponseService service = mock(ResponseService.class);
    when(client.responses()).thenReturn(service);
    when(service.createStreaming(any(ResponseCreateParams.class), any())).thenReturn(delegate);
    ResponseCreateParams params =
        ResponseCreateParams.builder().input("hello").model("test").build();
    try (StreamResponse<ResponseStreamEvent> stream =
        telemetry.instrument(client).responses().createStreaming(params)) {
      assertThat(stream.stream()).containsExactly(event);
    }

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("chat test").hasStatus(StatusData.unset()).hasException(null)));
  }

  @Override
  protected InstrumentationExtension getTesting() {
    return testing;
  }

  @Override
  protected OpenAIClient wrap(OpenAIClient client) {
    return telemetry.instrument(client);
  }

  @Override
  protected OpenAIClientAsync wrap(OpenAIClientAsync client) {
    return telemetry.instrument(client);
  }

  @Override
  protected List<Consumer<SpanDataAssert>> maybeWithTransportSpan(Consumer<SpanDataAssert> span) {
    return singletonList(span);
  }
}
