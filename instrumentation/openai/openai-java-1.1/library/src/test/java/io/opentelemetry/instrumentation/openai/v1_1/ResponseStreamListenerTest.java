/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.openai.core.ObjectMappers;
import com.openai.models.responses.Response;
import com.openai.models.responses.ResponseCreateParams;
import com.openai.models.responses.ResponseStreamEvent;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import org.junit.jupiter.api.Test;

class ResponseStreamListenerTest {

  @Test
  @SuppressWarnings("unchecked")
  void retainsLastResponseWhenTerminalEventHasNoResponse() throws JsonProcessingException {
    Context context = Context.root();
    ResponseCreateRequest request =
        ResponseCreateRequest.create(
            ResponseCreateParams.builder().input("hello").model("test-model").build(),
            OpenAiServerAddress.EMPTY);
    Instrumenter<ResponseCreateRequest, OpenAiResponse> instrumenter = mock(Instrumenter.class);
    ResponseStreamListener listener = new ResponseStreamListener(context, request, instrumenter);
    ResponseStreamEvent created =
        parse("{\"type\":\"response.created\",\"response\":{\"id\":\"resp_1\"}}");
    Response response = created.asCreated()._response().asKnown().orElseThrow(AssertionError::new);

    listener.onChunk(created);
    listener.onChunk(parse("{\"type\":\"response.completed\"}"));
    listener.endSpan(null);

    verify(instrumenter)
        .end(
            eq(context),
            eq(request),
            argThat(argument -> argument.getResponse() == response),
            isNull());
  }

  private static ResponseStreamEvent parse(String json) throws JsonProcessingException {
    return ObjectMappers.jsonMapper().readValue(json, ResponseStreamEvent.class);
  }
}
