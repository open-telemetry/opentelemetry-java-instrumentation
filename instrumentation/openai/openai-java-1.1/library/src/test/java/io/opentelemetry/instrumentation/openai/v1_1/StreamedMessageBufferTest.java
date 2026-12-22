/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.openai.core.ObjectMappers;
import com.openai.models.chat.completions.ChatCompletionChunk;
import io.opentelemetry.instrumentation.openai.v1_1.StreamedMessageBuffer.ToolCallBuffer;
import org.junit.jupiter.api.Test;

class StreamedMessageBufferTest {

  @Test
  void retainsToolCallMetadataWithoutCapturingContent() throws JsonProcessingException {
    StreamedMessageBuffer buffer = new StreamedMessageBuffer(0, false);
    buffer.append(
        parse(
            "{\"content\":\"hidden\","
                + "\"tool_calls\":[{\"index\":0,\"id\":\"call_0\",\"type\":\"function\","
                + "\"function\":{\"name\":\"weather\"}}]}"));
    buffer.append(parse("{\"tool_calls\":[{\"index\":0,\"function\":{\"arguments\":\"{}\"}}]}"));

    assertThat(buffer.content()).isNull();
    assertThat(buffer.toolCalls())
        .singleElement()
        .satisfies(call -> {
          assertThat(call.id()).isEqualTo("call_0");
          assertThat(call.type()).isEqualTo("function");
          assertThat(call.functionName()).isEqualTo("weather");
          assertThat(call.functionArguments()).isNull();
        });
  }

  @Test
  void retainsToolCallTypeAfterNonStringType() throws JsonProcessingException {
    StreamedMessageBuffer buffer = new StreamedMessageBuffer(0, false);
    buffer.append(parse("{\"tool_calls\":[{\"index\":0,\"type\":\"function\"}]}"));
    buffer.append(parse("{\"tool_calls\":[{\"index\":0,\"type\":42}]}"));

    assertThat(buffer.toolCalls())
        .singleElement()
        .extracting(ToolCallBuffer::type)
        .isEqualTo("function");
  }

  @Test
  void handlesMissingToolCallFields() throws JsonProcessingException {
    StreamedMessageBuffer buffer = new StreamedMessageBuffer(0, true);
    buffer.append(parse("{\"tool_calls\":[{\"id\":\"ignored\"},{\"index\":0}]}"));
    buffer.append(
        parse(
            "{\"tool_calls\":[{\"index\":0,\"id\":\"call_0\","
                + "\"function\":{\"name\":\"weather\",\"arguments\":\"{\"}},"
                + "{\"index\":0,\"function\":{\"arguments\":\"}\"}}]}"));

    assertThat(buffer.toolCalls())
        .singleElement()
        .satisfies(call -> {
          assertThat(call.id()).isEqualTo("call_0");
          assertThat(call.type()).isNull();
          assertThat(call.functionName()).isEqualTo("weather");
          assertThat(call.functionArguments()).isEqualTo("{}");
        });
  }

  private static ChatCompletionChunk.Choice.Delta parse(String json)
      throws JsonProcessingException {
    return ObjectMappers.jsonMapper().readValue(json, ChatCompletionChunk.Choice.Delta.class);
  }
}
