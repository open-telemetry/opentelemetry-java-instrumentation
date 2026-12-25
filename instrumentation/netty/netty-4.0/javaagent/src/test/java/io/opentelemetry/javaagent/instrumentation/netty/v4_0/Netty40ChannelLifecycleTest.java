/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v4_0;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static java.util.concurrent.TimeUnit.SECONDS;

import io.netty.bootstrap.Bootstrap;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.handler.codec.PrematureChannelClosureException;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.HttpClientCodec;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponse;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.util.CharsetUtil;
import io.netty.util.ReferenceCountUtil;
import io.netty.util.concurrent.DefaultEventExecutorGroup;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.channels.ClosedChannelException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class Netty40ChannelLifecycleTest {

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @ParameterizedTest
  @CsvSource({"false, false", "true, false", "false, true"})
  void endsClientRequestWhenChannelClosesBeforeResponseCompletes(
      boolean partialResponse, boolean failOnMissingResponse) {
    AtomicReference<Throwable> caught = new AtomicReference<>();
    EmbeddedChannel channel =
        new EmbeddedChannel(
            new HttpClientCodec(4096, 8192, 8192, failOnMissingResponse),
            new ChannelInboundHandlerAdapter() {
              @Override
              public void channelInactive(ChannelHandlerContext ctx) throws Exception {
                testing.runWithSpan("close callback", () -> {});
                super.channelInactive(ctx);
              }

              @Override
              public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
                caught.set(cause);
              }
            });
    try {
      testing.runWithSpan("caller", () -> writeClientRequest(channel));
      if (partialResponse) {
        // A body larger than the maximum chunk size makes even 4.0.0 emit headers before EOF.
        assertThat(
                channel.writeInbound(
                    Unpooled.copiedBuffer(
                        "HTTP/1.1 200 OK\r\nContent-Length: 10000\r\n\r\nx", CharsetUtil.US_ASCII)))
            .isTrue();
      }
      assertThat(testing.spans()).extracting(SpanData::getName).containsExactly("caller");
    } finally {
      finish(channel);
    }

    Throwable expected;
    if (failOnMissingResponse) {
      expected = caught.get();
      assertThat(expected).isInstanceOf(PrematureChannelClosureException.class);
    } else {
      assertThat(caught.get()).isNull();
      expected = new ClosedChannelException();
    }
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("caller").hasNoParent(),
            span ->
                span.hasName("GET")
                    .hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasStatus(StatusData.error())
                    .hasException(expected)
                    .satisfies(data ->
                        assertThat(data.getAttributes().get(HTTP_RESPONSE_STATUS_CODE))
                            .isEqualTo(partialResponse ? 200L : null)),
            span -> span.hasName("close callback").hasParent(trace.getSpan(0))));
  }

  @ParameterizedTest
  @CsvSource({"false, true", "true, true", "true, false"})
  void waitsForOffloadedCodecBeforeEndingClosedRequest(
      boolean partialResponse, boolean failOnMissingResponse) throws Exception {
    NioEventLoopGroup eventLoop = new NioEventLoopGroup(1);
    DefaultEventExecutorGroup codecExecutor = new DefaultEventExecutorGroup(1);
    CountDownLatch inactiveForwarded = new CountDownLatch(1);
    CountDownLatch releaseCodec = new CountDownLatch(1);
    CountDownLatch headersReceived = new CountDownLatch(1);
    AtomicReference<Throwable> caught = new AtomicReference<>();
    Channel channel = null;
    try (ServerSocket server = new ServerSocket(0)) {
      codecExecutor.submit(() -> {}).sync();
      channel =
          new Bootstrap()
              .group(eventLoop)
              .channel(NioSocketChannel.class)
              .handler(
                  new ChannelInitializer<SocketChannel>() {
                    @Override
                    protected void initChannel(SocketChannel ch) {
                      ch.pipeline()
                          .addLast(
                              codecExecutor,
                              "codec",
                              new HttpClientCodec(4096, 8192, 8192, failOnMissingResponse));
                      ch.pipeline()
                          .addLast(
                              new ChannelInboundHandlerAdapter() {
                                @Override
                                public void channelRead(ChannelHandlerContext ctx, Object msg) {
                                  if (msg instanceof HttpResponse) {
                                    headersReceived.countDown();
                                  }
                                  ReferenceCountUtil.release(msg);
                                }

                                @Override
                                public void channelInactive(ChannelHandlerContext ctx)
                                    throws Exception {
                                  testing.runWithSpan("close callback", () -> {});
                                  super.channelInactive(ctx);
                                }

                                @Override
                                public void exceptionCaught(
                                    ChannelHandlerContext ctx, Throwable t) {
                                  caught.set(t);
                                }
                              });
                    }
                  })
              .connect("127.0.0.1", server.getLocalPort())
              .sync()
              .channel();
      channel
          .pipeline()
          .addBefore(
              codecExecutor,
              "io.opentelemetry.javaagent.instrumentation.netty.v4_0.client.HttpClientTracingHandler",
              "delay-codec",
              new ChannelInboundHandlerAdapter() {
                @Override
                public void channelInactive(ChannelHandlerContext ctx) throws Exception {
                  ctx.fireChannelInactive();
                  inactiveForwarded.countDown();
                  if (!releaseCodec.await(10, SECONDS)) {
                    throw new IllegalStateException("codec was not released");
                  }
                }
              });
      assertThat(channel.pipeline().context("codec").executor())
          .isSameAs(channel.pipeline().context("delay-codec").executor());
      try (Socket peer = server.accept()) {
        Channel client = channel;
        client
            .eventLoop()
            .submit(
                () -> testing.runWithSpan("caller", () -> client.writeAndFlush(newClientRequest())))
            .sync();
        // The codec must encode the request before the connection is closed.
        codecExecutor.submit(() -> {}).sync();
        if (partialResponse) {
          peer.getOutputStream()
              .write(
                  "HTTP/1.1 200 OK\r\nContent-Length: 10000\r\n\r\nx"
                      .getBytes(CharsetUtil.US_ASCII));
          peer.getOutputStream().flush();
          assertThat(headersReceived.await(10, SECONDS)).isTrue();
        }
        client.close().sync();
        assertThat(inactiveForwarded.await(10, SECONDS)).isTrue();
        // Drain the tracing event loop while the codec is still processing inactivity.
        client.eventLoop().submit(() -> {}).sync();
        assertThat(testing.spans())
            .extracting(SpanData::getName)
            .containsExactly("caller", "close callback");
        releaseCodec.countDown();
        codecExecutor.submit(() -> {}).sync();
        client.eventLoop().submit(() -> {}).sync();
      }

      Throwable expected = caught.get();
      if (failOnMissingResponse) {
        assertThat(expected).isInstanceOf(PrematureChannelClosureException.class);
      } else {
        assertThat(expected).isNull();
        expected = new ClosedChannelException();
      }
      Throwable expectedError = expected;
      testing.waitAndAssertTraces(trace ->
          trace.hasSpansSatisfyingExactly(
              span -> span.hasName("caller").hasNoParent(),
              span ->
                  span.hasName("GET")
                      .hasKind(SpanKind.CLIENT)
                      .hasParent(trace.getSpan(0))
                      .hasStatus(StatusData.error())
                      .hasException(expectedError)
                      .satisfies(data ->
                          assertThat(data.getAttributes().get(HTTP_RESPONSE_STATUS_CODE))
                              .isEqualTo(partialResponse ? 200L : null)),
              span -> span.hasName("close callback").hasParent(trace.getSpan(0))));
    } finally {
      releaseCodec.countDown();
      if (channel != null) {
        channel.close().syncUninterruptibly();
      }
      codecExecutor.shutdownGracefully();
      eventLoop.shutdownGracefully().syncUninterruptibly();
    }
  }

  @Test
  void endsClientRequestWhenWritePromiseFails() {
    IllegalStateException failure = new IllegalStateException("write failed");
    EmbeddedChannel channel = new EmbeddedChannel(failWrites(failure), new HttpClientCodec());
    try {
      ChannelPromise promise = channel.newPromise();
      assertThat(channel.writeAndFlush(newClientRequest(), promise)).isSameAs(promise);
      assertThat(promise.cause()).isSameAs(failure);
      assertThat(testing.spans()).hasSize(1);
    } finally {
      finish(channel);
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
  void endsBothClientRequestsWhenAnEarlierWriteListenerRetries() {
    IllegalStateException failure = new IllegalStateException("write failed");
    EmbeddedChannel channel = new EmbeddedChannel(new HttpClientCodec());
    try {
      ChannelPromise firstWrite = channel.newPromise();
      ChannelPromise retry = channel.newPromise();
      channel
          .pipeline()
          .addFirst(
              "hold-first-write",
              new ChannelOutboundHandlerAdapter() {
                @Override
                public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise)
                    throws Exception {
                  if (promise == firstWrite) {
                    ReferenceCountUtil.release(msg);
                  } else {
                    super.write(ctx, msg, promise);
                  }
                }
              });
      firstWrite.addListener(ignored -> channel.writeAndFlush(newClientRequest(), retry));
      channel.writeAndFlush(newClientRequest(), firstWrite);
      assertThat(firstWrite.isDone()).isFalse();
      firstWrite.setFailure(failure);
      assertThat(retry.isSuccess()).isTrue();
      assertThat(
              channel.writeInbound(
                  Unpooled.copiedBuffer(
                      "HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n", CharsetUtil.US_ASCII)))
          .isTrue();
    } finally {
      finish(channel);
    }

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("GET")
                    .hasKind(SpanKind.CLIENT)
                    .hasStatus(StatusData.error())
                    .hasException(failure)),
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("GET")
                    .hasKind(SpanKind.CLIENT)
                    .hasStatus(StatusData.unset())
                    .hasAttribute(HTTP_RESPONSE_STATUS_CODE, 200L)));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void usesWriteFailureWhenChannelClosesBeforePromiseNotification(boolean failOnMissingResponse)
      throws InterruptedException {
    IllegalStateException failure = new IllegalStateException("write failed");
    AtomicReference<Throwable> caught = new AtomicReference<>();
    CountDownLatch listenerNotified = new CountDownLatch(1);
    CountDownLatch releaseNotifications = new CountDownLatch(1);
    DefaultEventExecutorGroup applicationExecutor = new DefaultEventExecutorGroup(1);
    try {
      EmbeddedChannel channel =
          new EmbeddedChannel(
              failWrites(failure),
              new HttpClientCodec(4096, 8192, 8192, failOnMissingResponse),
              new ChannelInboundHandlerAdapter() {
                @Override
                public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
                  caught.set(cause);
                }
              });
      try {
        channel
            .pipeline()
            .addLast(applicationExecutor, "application", new ChannelInboundHandlerAdapter());
        ChannelHandlerContext application = channel.pipeline().context("application");
        ChannelPromise promise = application.newPromise();
        promise.addListener(ignored -> listenerNotified.countDown());
        // Keep promise notifications queued while the channel event loop processes the close.
        application
            .executor()
            .submit(() -> {
              releaseNotifications.await();
              return null;
            });
        application.writeAndFlush(newClientRequest(), promise);
        assertThat(promise.cause()).isSameAs(failure);
      } finally {
        finish(channel);
      }

      assertThat(listenerNotified.getCount()).isEqualTo(1);
      assertThat(testing.spans()).hasSize(1);
      if (failOnMissingResponse) {
        assertThat(caught.get()).isInstanceOf(PrematureChannelClosureException.class);
      } else {
        assertThat(caught.get()).isNull();
      }
    } finally {
      releaseNotifications.countDown();
      applicationExecutor.shutdownGracefully(0, 10, SECONDS);
      assertThat(applicationExecutor.awaitTermination(10, SECONDS)).isTrue();
    }

    assertThat(listenerNotified.getCount()).isZero();
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("GET")
                .hasKind(SpanKind.CLIENT)
                .hasStatus(StatusData.error())
                .hasException(failure)));
  }

  @Test
  void writesRequestWithVoidPromise() {
    EmbeddedChannel channel = new EmbeddedChannel(new HttpClientCodec());
    try {
      channel.writeAndFlush(newClientRequest(), channel.voidPromise());
      Object encoded = channel.readOutbound();
      try {
        assertThat(encoded).isNotNull();
      } finally {
        ReferenceCountUtil.release(encoded);
      }
    } finally {
      finish(channel);
    }

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("GET")
                .hasKind(SpanKind.CLIENT)
                .hasStatus(StatusData.error())
                .hasException(new ClosedChannelException())));
  }

  @Test
  void endsServerRequestWhenChannelClosesWithoutResponse() {
    EmbeddedChannel channel = new EmbeddedChannel(new HttpServerCodec());
    try {
      channel.writeInbound(
          Unpooled.copiedBuffer("GET / HTTP/1.1\r\nHost: localhost\r\n\r\n", CharsetUtil.US_ASCII));
      assertThat(testing.spans()).isEmpty();
    } finally {
      finish(channel);
    }

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("GET").hasKind(SpanKind.SERVER).hasNoParent()));
  }

  @Test
  void doesNotCarryPartialResponseIntoNextRequestAfterException() {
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
    IllegalStateException firstFailure = new IllegalStateException("after response headers");
    IllegalStateException secondFailure = new IllegalStateException("before response headers");
    try {
      writeClientRequest(channel);
      assertThat(
              channel.writeInbound(
                  Unpooled.copiedBuffer(
                      "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n",
                      CharsetUtil.US_ASCII)))
          .isTrue();
      channel.pipeline().fireExceptionCaught(firstFailure);
      assertThat(caught.get()).isSameAs(firstFailure);
      channel.writeInbound(Unpooled.copiedBuffer("1\r\nx\r\n0\r\n\r\n", CharsetUtil.US_ASCII));

      writeClientRequest(channel);
      channel.pipeline().fireExceptionCaught(secondFailure);
      assertThat(caught.get()).isSameAs(secondFailure);
    } finally {
      finish(channel);
    }

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("GET")
                    .hasKind(SpanKind.CLIENT)
                    .hasNoParent()
                    .hasStatus(StatusData.error())
                    .hasException(firstFailure)
                    .hasAttribute(HTTP_RESPONSE_STATUS_CODE, 200L)),
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("GET")
                    .hasKind(SpanKind.CLIENT)
                    .hasNoParent()
                    .hasStatus(StatusData.error())
                    .hasException(secondFailure)
                    .satisfies(data ->
                        assertThat(data.getAttributes().get(HTTP_RESPONSE_STATUS_CODE)).isNull())));
  }

  private static ChannelOutboundHandlerAdapter failWrites(Throwable failure) {
    return new ChannelOutboundHandlerAdapter() {
      @Override
      public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
        ReferenceCountUtil.release(msg);
        promise.setFailure(failure);
      }
    };
  }

  private static void writeClientRequest(EmbeddedChannel channel) {
    channel.writeOutbound(newClientRequest());
  }

  private static DefaultFullHttpRequest newClientRequest() {
    DefaultFullHttpRequest request =
        new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/");
    request.headers().set("Host", "localhost");
    return request;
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
