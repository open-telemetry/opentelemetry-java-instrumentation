/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import static java.util.Collections.singletonList;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.openai.core.ObjectMappers;
import com.openai.models.chat.completions.ChatCompletionChunk;
import io.opentelemetry.api.common.KeyValue;
import io.opentelemetry.api.common.Value;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class StreamedMessageBufferTest {

  @Test
  void retainsToolCallType() throws JsonProcessingException {
    StreamedMessageBuffer buffer = new StreamedMessageBuffer(0, false);
    buffer.append(
        parse(
            "{\"tool_calls\":[{\"index\":0,\"id\":\"call_0\",\"type\":\"function\","
                + "\"function\":{\"name\":\"weather\"}}]}"));
    buffer.append(parse("{\"tool_calls\":[{\"index\":0,\"function\":{\"arguments\":\"{}\"}}]}"));

    Map<String, Value<?>> fields = new HashMap<>();
    fields.put("id", Value.of("call_0"));
    fields.put("type", Value.of("function"));
    fields.put("function", Value.of(KeyValue.of("name", Value.of("weather"))));
    Value<?> call = Value.of(fields);
    assertThat(buffer.toEventBody())
        .isEqualTo(Value.of(KeyValue.of("tool_calls", Value.of(singletonList(call)))));
  }

  @Test
  void retainsToolCallTypeAfterNonStringType() throws JsonProcessingException {
    StreamedMessageBuffer buffer = new StreamedMessageBuffer(0, false);
    buffer.append(parse("{\"tool_calls\":[{\"index\":0,\"type\":\"function\"}]}"));
    buffer.append(parse("{\"tool_calls\":[{\"index\":0,\"type\":42}]}"));

    Map<String, Value<?>> fields = new HashMap<>();
    fields.put("type", Value.of("function"));
    fields.put("function", Value.of(new HashMap<>()));
    Value<?> call = Value.of(fields);
    assertThat(buffer.toEventBody())
        .isEqualTo(Value.of(KeyValue.of("tool_calls", Value.of(singletonList(call)))));
  }

  @Test
  void handlesMissingToolCallFields() throws JsonProcessingException {
    StreamedMessageBuffer buffer = new StreamedMessageBuffer(0, true);
    buffer.append(parse("{\"tool_calls\":[{\"id\":\"ignored\"},{\"index\":0}]}"));
    buffer.append(
        parse(
            "{\"tool_calls\":[{\"index\":0,\"id\":\"call_0\","
                + "\"function\":{\"name\":\"weather\"}},"
                + "{\"index\":0,\"function\":{\"arguments\":\"{}\"}}]}"));

    Value<?> function =
        Value.of(
            KeyValue.of("name", Value.of("weather")), KeyValue.of("arguments", Value.of("{}")));
    Map<String, Value<?>> fields = new HashMap<>();
    fields.put("id", Value.of("call_0"));
    fields.put("function", function);
    Value<?> call = Value.of(fields);
    assertThat(buffer.toEventBody())
        .isEqualTo(Value.of(KeyValue.of("tool_calls", Value.of(singletonList(call)))));
  }

  private static ChatCompletionChunk.Choice.Delta parse(String json)
      throws JsonProcessingException {
    return ObjectMappers.jsonMapper().readValue(json, ChatCompletionChunk.Choice.Delta.class);
  }
}
