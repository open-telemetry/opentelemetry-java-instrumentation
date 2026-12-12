/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.netty.v4_1;

import static io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpServerTest.TEST_HEADERS;

import io.netty.channel.ChannelPipeline;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.codec.http2.Http2StreamFrameToHttpObjectCodec;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.HttpServerInstrumentationExtension;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.extension.RegisterExtension;

class Netty41ServerTest extends AbstractNetty41ServerTest {

  @RegisterExtension
  static final InstrumentationExtension testing = HttpServerInstrumentationExtension.forLibrary();

  @Override
  protected void configurePipeline(ChannelPipeline channelPipeline) {
    getAddAfterHandler(channelPipeline)
        .ifPresent(afterHandler -> addTelemetryHandler(afterHandler, channelPipeline));
  }

  private static Optional<String> getAddAfterHandler(ChannelPipeline channelPipeline) {
    List<String> names = channelPipeline.names();
    String httpServerCodecName = HttpServerCodec.class.getSimpleName() + "#0";
    String http2ServerCodecName = Http2StreamFrameToHttpObjectCodec.class.getSimpleName() + "#0";

    if (names.contains(httpServerCodecName)) {
      return Optional.of(httpServerCodecName);
    }

    if (names.contains(http2ServerCodecName)) {
      return Optional.of(http2ServerCodecName);
    }

    return Optional.empty();
  }

  private static void addTelemetryHandler(String afterHandler, ChannelPipeline channelPipeline) {
    channelPipeline.addAfter(
        afterHandler,
        NettyServerTelemetry.class.getName(),
        NettyServerTelemetry.builder(testing.getOpenTelemetry())
            .setRequestHeaders(TEST_HEADERS)
            .setResponseHeaders(TEST_HEADERS)
            .build()
            .createCombinedHandler());
  }
}
