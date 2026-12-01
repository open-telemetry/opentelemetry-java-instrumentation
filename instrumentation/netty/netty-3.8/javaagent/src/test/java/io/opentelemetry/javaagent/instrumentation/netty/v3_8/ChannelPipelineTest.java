/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v3_8;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.util.ArrayList;
import java.util.List;
import org.jboss.netty.channel.ChannelPipeline;
import org.jboss.netty.channel.Channels;
import org.jboss.netty.channel.SimpleChannelHandler;
import org.jboss.netty.handler.codec.http.HttpClientCodec;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ChannelPipelineTest {

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void shouldNotAddTracingHandlerWhenAdditionFails(boolean addBefore) {
    ChannelPipeline pipeline = Channels.pipeline();
    pipeline.addLast("http", new SimpleChannelHandler());
    pipeline.addLast("other", new SimpleChannelHandler());
    List<String> originalNames = new ArrayList<>(pipeline.getNames());
    HttpClientCodec handler = new HttpClientCodec();

    assertThatThrownBy(
            () -> {
              if (addBefore) {
                pipeline.addBefore("other", "http", handler);
              } else {
                pipeline.addLast("http", handler);
              }
            })
        .isInstanceOf(IllegalArgumentException.class);

    assertThat(pipeline.getNames()).containsExactlyElementsOf(originalNames);

    HttpClientCodec nextHandler = new HttpClientCodec();
    pipeline.addLast("codec", nextHandler);
    assertThat(pipeline.get("codec")).isSameAs(nextHandler);
    assertThat(pipeline.getLast().getClass().getSimpleName()).isEqualTo("HttpClientTracingHandler");
  }
}
