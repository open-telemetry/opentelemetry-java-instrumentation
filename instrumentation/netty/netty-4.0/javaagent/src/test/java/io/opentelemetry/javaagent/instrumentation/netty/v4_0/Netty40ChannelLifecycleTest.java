/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v4_0;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;

import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.HttpClientCodec;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.util.CharsetUtil;
import io.netty.util.ReferenceCountUtil;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.nio.channels.ClosedChannelException;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class Netty40ChannelLifecycleTest {

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void endsClientRequestWhenChannelClosesBeforeResponseCompletes(boolean partialResponse) {
    EmbeddedChannel channel = new EmbeddedChannel(new HttpClientCodec());
    try {
      DefaultFullHttpRequest request =
          new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/");
      request.headers().set("Host", "localhost");
      channel.writeOutbound(request);
      if (partialResponse) {
        channel.writeInbound(
            Unpooled.copiedBuffer(
                "HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nx", CharsetUtil.US_ASCII));
      }
      assertThat(testing.spans()).isEmpty();
    } finally {
      finish(channel);
    }

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(
                span ->
                    span.hasName("GET")
                        .hasKind(SpanKind.CLIENT)
                        .hasNoParent()
                        .hasStatus(StatusCode.ERROR)
                        .hasException(new ClosedChannelException())));
  }

  @Test
  void endsServerRequestWhenChannelClosesWithoutResponse() {
    EmbeddedChannel channel = new EmbeddedChannel(new HttpServerCodec());
    try {
      channel.writeInbound(
          Unpooled.copiedBuffer(
              "GET / HTTP/1.1\r\nHost: localhost\r\n\r\n", CharsetUtil.US_ASCII));
      assertThat(testing.spans()).isEmpty();
    } finally {
      finish(channel);
    }

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("GET").hasKind(SpanKind.SERVER).hasNoParent()));
  }

  @Test
  void endsClientRequestOnExceptionAfterResponseHeaders() {
    AtomicReference<Throwable> caught = new AtomicReference<>();
    EmbeddedChannel channel =
        new EmbeddedChannel(
            new HttpClientCodec(),
            new ChannelInboundHandlerAdapter() {
              @Override
              public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
                caught.set(cause);
              }
            });
    IllegalStateException failure = new IllegalStateException("response failed");
    try {
      DefaultFullHttpRequest request =
          new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/");
      request.headers().set("Host", "localhost");
      channel.writeOutbound(request);
      channel.writeInbound(
          Unpooled.copiedBuffer(
              "HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nx", CharsetUtil.US_ASCII));
      channel.pipeline().fireExceptionCaught(failure);
      assertThat(caught.get()).isSameAs(failure);
    } finally {
      finish(channel);
    }

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(
                span ->
                    span.hasName("GET")
                        .hasKind(SpanKind.CLIENT)
                        .hasNoParent()
                        .hasStatus(StatusCode.ERROR)
                        .hasException(failure)));
  }

  private static void finish(EmbeddedChannel channel) {
    try {
      channel.finish();
    } finally {
      Object message;
      while ((message = channel.readInbound()) != null) {
        ReferenceCountUtil.release(message);
      }
      while ((message = channel.readOutbound()) != null) {
        ReferenceCountUtil.release(message);
      }
    }
  }
}
