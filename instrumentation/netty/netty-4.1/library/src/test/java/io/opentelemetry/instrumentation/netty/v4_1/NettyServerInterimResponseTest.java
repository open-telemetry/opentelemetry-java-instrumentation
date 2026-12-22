/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.netty.v4_1;

import static io.netty.handler.codec.http.HttpResponseStatus.CONTINUE;
import static io.netty.handler.codec.http.HttpResponseStatus.OK;
import static io.netty.handler.codec.http.HttpVersion.HTTP_1_1;
import static io.opentelemetry.api.common.AttributeKey.longKey;
import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static org.assertj.core.api.Assertions.assertThat;

import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.util.ReferenceCountUtil;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class NettyServerInterimResponseTest {

  @RegisterExtension
  private static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @Test
  void interimResponseDoesNotEndServerSpan() {
    NettyServerTelemetry telemetry =
        NettyServerTelemetry.builder(testing.getOpenTelemetry()).build();
    EmbeddedChannel channel =
        new EmbeddedChannel(
            telemetry.createCombinedHandler(),
            new ChannelInboundHandlerAdapter() {
              @Override
              public void channelRead(ChannelHandlerContext ctx, Object msg) {
                try {
                  ctx.writeAndFlush(
                      new DefaultFullHttpResponse(HTTP_1_1, CONTINUE, Unpooled.EMPTY_BUFFER));
                  ctx.writeAndFlush(
                      new DefaultFullHttpResponse(HTTP_1_1, OK, Unpooled.EMPTY_BUFFER));
                } finally {
                  ReferenceCountUtil.release(msg);
                }
              }
            });

    FullHttpRequest request =
        new DefaultFullHttpRequest(HTTP_1_1, HttpMethod.POST, "/upload", Unpooled.EMPTY_BUFFER);
    request.headers().set("Host", "localhost");
    request.headers().set("Expect", "100-continue");

    channel.writeInbound(request);
    channel.finishAndReleaseAll();

    List<SpanData> spans = testing.waitForTraces(1).get(0);
    assertThat(spans).hasSize(1);
    assertThat(spans.get(0).getAttributes().get(longKey("http.response.status_code")))
        .isEqualTo(200L);
  }

  @Test
  void failedInterimResponseWriteEndsServerSpanWithError() {
    NettyServerTelemetry telemetry =
        NettyServerTelemetry.builder(testing.getOpenTelemetry()).build();
    EmbeddedChannel channel =
        new EmbeddedChannel(
            new ChannelOutboundHandlerAdapter() {
              @Override
              public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
                ReferenceCountUtil.release(msg);
                promise.setFailure(new IOException("write failed"));
              }
            },
            telemetry.createCombinedHandler(),
            new ChannelInboundHandlerAdapter() {
              @Override
              public void channelRead(ChannelHandlerContext ctx, Object msg) {
                ReferenceCountUtil.release(msg);
                ctx.writeAndFlush(
                    new DefaultFullHttpResponse(HTTP_1_1, CONTINUE, Unpooled.EMPTY_BUFFER));
              }
            });

    FullHttpRequest request =
        new DefaultFullHttpRequest(HTTP_1_1, HttpMethod.POST, "/upload", Unpooled.EMPTY_BUFFER);
    request.headers().set("Host", "localhost");
    request.headers().set("Expect", "100-continue");

    channel.writeInbound(request);
    channel.finishAndReleaseAll();

    List<SpanData> spans = testing.waitForTraces(1).get(0);
    assertThat(spans).hasSize(1);
    assertThat(spans.get(0).getAttributes().get(stringKey("error.type")))
        .isEqualTo(IOException.class.getName());
  }
}
