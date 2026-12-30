/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.netty.v4_1;

import static io.netty.handler.codec.http.HttpHeaderNames.CONTENT_LENGTH;
import static io.netty.handler.codec.http.HttpHeaderNames.CONTENT_TYPE;
import static io.netty.handler.codec.http.HttpResponseStatus.INTERNAL_SERVER_ERROR;
import static io.netty.handler.codec.http.HttpVersion.HTTP_1_1;
import static io.opentelemetry.instrumentation.testing.junit.http.HttpServerTestOptions.DEFAULT_HTTP_ATTRIBUTES_WITHOUT_ROUTE;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.CAPTURE_HEADERS;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.ERROR;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.EXCEPTION;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.INDEXED_CHILD;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.INDEXED_CHILD_FROM_REQUEST_BODY;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.NOT_FOUND;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.QUERY_PARAM;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.REDIRECT;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.SUCCESS;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.codec.http.HttpServerUpgradeHandler;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.handler.codec.http.QueryStringDecoder;
import io.netty.handler.codec.http2.CleartextHttp2ServerUpgradeHandler;
import io.netty.handler.codec.http2.Http2CodecUtil;
import io.netty.handler.codec.http2.Http2FrameCodecBuilder;
import io.netty.handler.codec.http2.Http2MultiplexHandler;
import io.netty.handler.codec.http2.Http2ServerUpgradeCodec;
import io.netty.handler.codec.http2.Http2StreamChannel;
import io.netty.handler.codec.http2.Http2StreamFrameToHttpObjectCodec;
import io.netty.handler.logging.LogLevel;
import io.netty.handler.logging.LoggingHandler;
import io.netty.util.AsciiString;
import io.netty.util.CharsetUtil;
import io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpServerTest;
import io.opentelemetry.instrumentation.testing.junit.http.HttpServerTestOptions;
import io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint;
import java.net.URI;

public abstract class AbstractNetty41LatestServerTest
    extends AbstractHttpServerTest<EventLoopGroup> {

  private static final LoggingHandler loggingHandler =
      new LoggingHandler(AbstractNetty41LatestServerTest.class, LogLevel.DEBUG);
  private final Http2StreamFrameToHttpObjectCodec http2Codec =
      new Http2StreamFrameToHttpObjectCodec(true);

  protected abstract void configurePipeline(ChannelPipeline channelPipeline);

  @Override
  protected void configure(HttpServerTestOptions options) {
    options.setTestException(false);
    options.setHttpAttributes(unused -> DEFAULT_HTTP_ATTRIBUTES_WITHOUT_ROUTE);
    options.setTestHttpBodyPipelining(true);
  }

  @Override
  protected EventLoopGroup setupServer() {
    NioEventLoopGroup eventLoopGroup = new NioEventLoopGroup();

    ServerBootstrap bootstrap =
        new ServerBootstrap()
            .group(eventLoopGroup)
            .handler(loggingHandler)
            .childHandler(
                new ChannelInitializer<SocketChannel>() {
                  @Override
                  protected void initChannel(SocketChannel socketChannel) {
                    ChannelPipeline pipeline = socketChannel.pipeline();
                    pipeline.addFirst("logger", loggingHandler);
                    pipeline.addLast(http2SupportedHandler());
                    pipeline.addLast(new HttpObjectAggregator(65536));
                    pipeline.addLast(new HttpHandler());
                    configurePipeline(pipeline);
                  }
                })
            .channel(NioServerSocketChannel.class);
    try {
      bootstrap.bind(port).sync();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while binding Netty server", e);
    }

    return eventLoopGroup;
  }

  /*
   * Handles http/1.1, http/2 and Http/2 upgrade path
   */
  private CleartextHttp2ServerUpgradeHandler http2SupportedHandler() {
    HttpServerCodec sourceCodec = new HttpServerCodec();

    // h2c via "Upgrade: h2c" header
    HttpServerUpgradeHandler upgradeHandler =
        new HttpServerUpgradeHandler(
            sourceCodec,
            protocol ->
                AsciiString.contentEquals(Http2CodecUtil.HTTP_UPGRADE_PROTOCOL_NAME, protocol)
                    ? new Http2ServerUpgradeCodec(
                        Http2FrameCodecBuilder.forServer().build(),
                        new Http2MultiplexHandler(new Http2StreamInitializer()))
                    : null,
            65536);

    // h2c via prior knowledge (client sends the HTTP/2 preface directly)
    ChannelHandler priorKnowledgeHandler =
        new ChannelInitializer<Channel>() {
          @Override
          protected void initChannel(Channel ch) {
            ch.pipeline()
                .addLast(
                    Http2FrameCodecBuilder.forServer().build(),
                    new Http2MultiplexHandler(new Http2StreamInitializer()));
          }

          @Override
          public void handlerAdded(ChannelHandlerContext ctx) {
            ChannelPipeline p = ctx.pipeline();
            p.addAfter(ctx.name(), "h2-frame-codec", Http2FrameCodecBuilder.forServer().build());
            p.addAfter(
                "h2-frame-codec",
                "h2-multiplex",
                new Http2MultiplexHandler(new Http2StreamInitializer()));
            p.remove(this);
          }
        };

    return new CleartextHttp2ServerUpgradeHandler(
        sourceCodec, upgradeHandler, priorKnowledgeHandler);
  }

  private final class Http2StreamInitializer extends ChannelInitializer<Channel> {
    @Override
    protected void initChannel(Channel ch) {
      ChannelPipeline streamChannel = ch.pipeline();
      streamChannel.addLast(http2Codec); // HTTP/2 frames <-> HttpRequest/HttpResponse
      streamChannel.addLast(new HttpObjectAggregator(65536));
      streamChannel.addLast(new HttpHandler());
      configurePipeline(streamChannel);
    }
  }

  @Override
  protected void stopServer(EventLoopGroup server) {
    server.shutdownGracefully();
  }

  private static class HttpHandler extends SimpleChannelInboundHandler<Object> {

    @Override
    protected void channelRead0(ChannelHandlerContext ctx, Object msg) {
      if (msg instanceof HttpRequest) {
        HttpVersion responseProtocol = getResponseProtocolVersion(ctx);
        HttpRequest request = (HttpRequest) msg;
        URI uri = URI.create(request.uri());
        ServerEndpoint endpoint = ServerEndpoint.forPath(uri.getPath());
        ctx.write(controller(endpoint, () -> handle(request, uri, endpoint, responseProtocol)));
      }
    }

    private static Object handle(
        HttpRequest request, URI uri, ServerEndpoint endpoint, HttpVersion responseProtocol) {
      ByteBuf content;
      FullHttpResponse response;
      if (SUCCESS.equals(endpoint) || ERROR.equals(endpoint)) {
        content = Unpooled.copiedBuffer(endpoint.getBody(), CharsetUtil.UTF_8);
        response =
            new DefaultFullHttpResponse(
                responseProtocol, HttpResponseStatus.valueOf(endpoint.getStatus()), content);
      } else if (INDEXED_CHILD.equals(endpoint)) {
        content = Unpooled.copiedBuffer(endpoint.getBody(), CharsetUtil.UTF_8);
        endpoint.collectSpanAttributes(name ->
            new QueryStringDecoder(uri).parameters().get(name).stream().findFirst().orElse(""));
        response =
            new DefaultFullHttpResponse(
                responseProtocol, HttpResponseStatus.valueOf(endpoint.getStatus()), content);
      } else if (INDEXED_CHILD_FROM_REQUEST_BODY.equals(endpoint)) {
        String body = ((FullHttpRequest) request).content().toString(CharsetUtil.UTF_8);
        content = Unpooled.copiedBuffer(body, CharsetUtil.UTF_8);
        bodyConsumer(endpoint, body);
        response =
            new DefaultFullHttpResponse(
                responseProtocol, HttpResponseStatus.valueOf(endpoint.getStatus()), content);
      } else if (QUERY_PARAM.equals(endpoint)) {
        content = Unpooled.copiedBuffer(uri.getQuery(), CharsetUtil.UTF_8);
        response =
            new DefaultFullHttpResponse(
                responseProtocol, HttpResponseStatus.valueOf(endpoint.getStatus()), content);
      } else if (REDIRECT.equals(endpoint)) {
        content = Unpooled.EMPTY_BUFFER;
        response =
            new DefaultFullHttpResponse(
                responseProtocol, HttpResponseStatus.valueOf(endpoint.getStatus()), content);
        response.headers().set(HttpHeaderNames.LOCATION, endpoint.getBody());
      } else if (CAPTURE_HEADERS.equals(endpoint)) {
        content = Unpooled.copiedBuffer(endpoint.getBody(), CharsetUtil.UTF_8);
        response =
            new DefaultFullHttpResponse(
                responseProtocol, HttpResponseStatus.valueOf(endpoint.getStatus()), content);
        response.headers().set("X-Test-Response", request.headers().get("X-Test-Request"));
      } else if (EXCEPTION.equals(endpoint)) {
        throw new IllegalStateException(endpoint.getBody());
      } else {
        content = Unpooled.copiedBuffer(NOT_FOUND.getBody(), CharsetUtil.UTF_8);
        response =
            new DefaultFullHttpResponse(
                responseProtocol, HttpResponseStatus.valueOf(NOT_FOUND.getStatus()), content);
      }
      response.headers().set(CONTENT_TYPE, "text/plain");
      response.headers().set(CONTENT_LENGTH, content.readableBytes());
      return response;
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
      ByteBuf content = Unpooled.copiedBuffer(cause.getMessage(), CharsetUtil.UTF_8);
      FullHttpResponse response =
          new DefaultFullHttpResponse(
              getResponseProtocolVersion(ctx), INTERNAL_SERVER_ERROR, content);
      response.headers().set(CONTENT_TYPE, "text/plain");
      response.headers().set(CONTENT_LENGTH, content.readableBytes());
      ctx.write(response);
    }

    @Override
    public void channelReadComplete(ChannelHandlerContext ctx) {
      ctx.flush();
    }

    private static HttpVersion getResponseProtocolVersion(ChannelHandlerContext ctx) {
      return ctx.channel() instanceof Http2StreamChannel
          ? HttpVersion.valueOf("HTTP/2.0")
          : HTTP_1_1;
    }
  }
}
