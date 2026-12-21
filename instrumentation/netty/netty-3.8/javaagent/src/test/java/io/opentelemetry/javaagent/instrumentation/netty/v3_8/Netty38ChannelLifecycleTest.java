/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v3_8;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.nio.channels.ClosedChannelException;
import org.jboss.netty.buffer.ChannelBuffer;
import org.jboss.netty.buffer.ChannelBuffers;
import org.jboss.netty.channel.Channel;
import org.jboss.netty.channel.ChannelFuture;
import org.jboss.netty.channel.ChannelHandlerContext;
import org.jboss.netty.channel.ChannelStateEvent;
import org.jboss.netty.channel.Channels;
import org.jboss.netty.channel.MessageEvent;
import org.jboss.netty.channel.SimpleChannelDownstreamHandler;
import org.jboss.netty.channel.SimpleChannelUpstreamHandler;
import org.jboss.netty.handler.codec.embedder.DecoderEmbedder;
import org.jboss.netty.handler.codec.embedder.EncoderEmbedder;
import org.jboss.netty.handler.codec.http.DefaultHttpRequest;
import org.jboss.netty.handler.codec.http.HttpClientCodec;
import org.jboss.netty.handler.codec.http.HttpMethod;
import org.jboss.netty.handler.codec.http.HttpRequest;
import org.jboss.netty.handler.codec.http.HttpResponse;
import org.jboss.netty.handler.codec.http.HttpServerCodec;
import org.jboss.netty.handler.codec.http.HttpVersion;
import org.jboss.netty.util.CharsetUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class Netty38ChannelLifecycleTest {

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void endsClientRequestWhenChannelClosesWithoutResponse() {
    EncoderEmbedder<ChannelBuffer> channel = new EncoderEmbedder<>(new HttpClientCodec());
    channel
        .getPipeline()
        .addBefore(
            "SINK",
            "application",
            new SimpleChannelUpstreamHandler() {
              @Override
              public void channelClosed(ChannelHandlerContext ctx, ChannelStateEvent event)
                  throws Exception {
                testing.runWithSpan("close callback", () -> {});
                super.channelClosed(ctx, event);
              }
            });
    try {
      testing.runWithSpan("caller", () -> channel.offer(newClientRequest()));
      assertThat(testing.spans()).extracting(SpanData::getName).containsExactly("caller");
    } finally {
      channel.finish();
    }

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("caller").hasNoParent(),
            span ->
                span.hasName("GET")
                    .hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasStatus(StatusData.error())
                    .hasException(new ClosedChannelException()),
            span -> span.hasName("close callback").hasParent(trace.getSpan(0))));
  }

  @Test
  void endsClientRequestWhenWriteFutureFails() {
    EncoderEmbedder<ChannelBuffer> channel = newClientWithDeferredWrites();
    IllegalStateException failure = new IllegalStateException("write failed");
    try {
      ChannelFuture write = channel.getPipeline().getChannel().write(newClientRequest());
      assertThat(testing.spans()).isEmpty();
      assertThat(write.setFailure(failure)).isTrue();
      assertThat(testing.spans()).hasSize(1);
    } finally {
      channel.finish();
    }

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("GET")
                .hasKind(SpanKind.CLIENT)
                .hasNoParent()
                .hasStatus(StatusData.error())
                .hasException(failure)));
  }

  @Test
  void lateWriteFailureDoesNotEndNextClientRequest() {
    EncoderEmbedder<ChannelBuffer> embedder = newClientWithDeferredWrites();
    Channel channel = embedder.getPipeline().getChannel();
    try {
      ChannelFuture firstWrite = channel.write(newClientRequest());
      respond(channel, "200 OK");
      assertThat(testing.spans()).hasSize(1);

      ChannelFuture secondWrite = channel.write(newClientRequest());
      assertThat(firstWrite.setFailure(new IllegalStateException("late write failure"))).isTrue();
      assertThat(testing.spans()).hasSize(1);
      respond(channel, "201 Created");
      assertThat(secondWrite.setSuccess()).isTrue();
    } finally {
      embedder.finish();
    }

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasKind(SpanKind.CLIENT)
                    .hasStatus(StatusData.unset())
                    .hasAttribute(HTTP_RESPONSE_STATUS_CODE, 200L)),
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasKind(SpanKind.CLIENT)
                    .hasStatus(StatusData.unset())
                    .hasAttribute(HTTP_RESPONSE_STATUS_CODE, 201L)));
  }

  @Test
  void runsResponseCallbackInCallerContext() {
    EncoderEmbedder<ChannelBuffer> embedder = new EncoderEmbedder<>(new HttpClientCodec());
    Channel channel = embedder.getPipeline().getChannel();
    embedder
        .getPipeline()
        .addBefore(
            "SINK",
            "application",
            new SimpleChannelUpstreamHandler() {
              @Override
              public void messageReceived(ChannelHandlerContext ctx, MessageEvent event)
                  throws Exception {
                if (event.getMessage() instanceof HttpResponse) {
                  testing.runWithSpan("response callback", () -> {});
                }
                super.messageReceived(ctx, event);
              }
            });
    try {
      testing.runWithSpan("caller", () -> embedder.offer(newClientRequest()));
      respond(channel, "200 OK");
    } finally {
      embedder.finish();
    }

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("caller").hasNoParent(),
            span ->
                span.hasName("GET")
                    .hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasStatus(StatusData.unset())
                    .hasAttribute(HTTP_RESPONSE_STATUS_CODE, 200L),
            span -> span.hasName("response callback").hasParent(trace.getSpan(0))));
  }

  @Test
  void endsServerRequestWhenChannelClosesWithoutResponse() {
    DecoderEmbedder<HttpRequest> channel = new DecoderEmbedder<>(new HttpServerCodec());
    try {
      channel.offer(
          ChannelBuffers.copiedBuffer(
              "GET / HTTP/1.1\r\nHost: localhost\r\n\r\n", CharsetUtil.US_ASCII));
      assertThat(testing.spans()).isEmpty();
    } finally {
      channel.finish();
    }

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("GET").hasKind(SpanKind.SERVER).hasNoParent()));
  }

  private static HttpRequest newClientRequest() {
    HttpRequest request = new DefaultHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/");
    request.headers().set("Host", "localhost");
    return request;
  }

  private static EncoderEmbedder<ChannelBuffer> newClientWithDeferredWrites() {
    EncoderEmbedder<ChannelBuffer> embedder = new EncoderEmbedder<>(new HttpClientCodec());
    embedder
        .getPipeline()
        .addFirst(
            "deferWrite",
            new SimpleChannelDownstreamHandler() {
              @Override
              public void writeRequested(ChannelHandlerContext ctx, MessageEvent event) {
                // Complete the future from the test, without sending an exception event.
              }
            });
    return embedder;
  }

  private static void respond(Channel channel, String status) {
    Channels.fireMessageReceived(
        channel,
        ChannelBuffers.copiedBuffer(
            "HTTP/1.1 " + status + "\r\nContent-Length: 0\r\n\r\n", CharsetUtil.US_ASCII));
  }
}
