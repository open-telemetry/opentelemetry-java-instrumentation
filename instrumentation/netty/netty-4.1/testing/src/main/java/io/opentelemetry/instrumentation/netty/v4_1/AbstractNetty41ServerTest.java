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
import io.netty.handler.codec.http.HttpHeaderValues;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.codec.http.HttpServerUpgradeHandler;
import io.netty.handler.codec.http.HttpUtil;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.handler.codec.http.QueryStringDecoder;
import io.netty.handler.codec.http2.DefaultHttp2Connection;
import io.netty.handler.codec.http2.Http2CodecUtil;
import io.netty.handler.codec.http2.Http2ServerUpgradeCodec;
import io.netty.handler.codec.http2.Http2StreamChannel;
import io.netty.handler.codec.http2.HttpConversionUtil;
import io.netty.handler.codec.http2.HttpToHttp2ConnectionHandler;
import io.netty.handler.codec.http2.HttpToHttp2ConnectionHandlerBuilder;
import io.netty.handler.codec.http2.InboundHttp2ToHttpAdapter;
import io.netty.handler.codec.http2.InboundHttp2ToHttpAdapterBuilder;
import io.netty.handler.logging.LogLevel;
import io.netty.handler.logging.LoggingHandler;
import io.netty.util.AsciiString;
import io.netty.util.CharsetUtil;
import io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpServerTest;
import io.opentelemetry.instrumentation.testing.junit.http.HttpServerTestOptions;
import io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint;
import java.net.URI;

public abstract class AbstractNetty41ServerTest extends AbstractHttpServerTest<EventLoopGroup> {

  private static final LoggingHandler loggingHandler =
      new LoggingHandler(AbstractNetty41ServerTest.class, LogLevel.DEBUG);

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
                    pipeline.addLast(new ServerInitializer());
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

  private static class ServerInitializer extends ChannelInitializer<SocketChannel> {
    private static final int MAX_CONTENT_LENGTH = 65536;

    @Override
    protected void initChannel(SocketChannel ch) {
      ChannelPipeline pipeline = ch.pipeline();
      pipeline.addLast("http-2-upgrade-codec", http2ServerUpgradeHandler());
      pipeline.addLast("http-1-aggregator", new HttpObjectAggregator(MAX_CONTENT_LENGTH));
      pipeline.addLast("app-handler", new HttpHandler());
    }

    private static CleartextHttp2ServerUpgrade http2ServerUpgradeHandler() {
      // 1. Build the HTTP/2 connection handler that translates HTTP/2 <->
      // FullHttpRequest/FullHttpResponse
      HttpToHttp2ConnectionHandler http2Handler = createHttp2ConnectionHandler();

      // 2. Configure HTTP/1.1 -> HTTP/2 cleartext upgrade
      HttpServerCodec sourceCodec = new HttpServerCodec();
      HttpServerUpgradeHandler upgradeHandler =
          new HttpServerUpgradeHandler(
              sourceCodec,
              protocol -> {
                if (AsciiString.contentEquals(
                    Http2CodecUtil.HTTP_UPGRADE_PROTOCOL_NAME, protocol)) {
                  return new Http2ServerUpgradeCodec(http2Handler);
                }
                return null;
              },
              MAX_CONTENT_LENGTH);

      // 3. Wrap with CleartextHttp2ServerUpgradeHandler to also catch HTTP/2 Prior-Knowledge
      return new CleartextHttp2ServerUpgrade(sourceCodec, upgradeHandler, http2Handler);
    }

    private static HttpToHttp2ConnectionHandler createHttp2ConnectionHandler() {
      DefaultHttp2Connection connection = new DefaultHttp2Connection(true);

      // Converts inbound HTTP/2 frames into FullHttpRequest objects
      InboundHttp2ToHttpAdapter listener =
          new InboundHttp2ToHttpAdapterBuilder(connection)
              .propagateSettings(false)
              .validateHttpHeaders(true)
              .maxContentLength(MAX_CONTENT_LENGTH)
              .build();

      // Converts outbound FullHttpResponse objects back into HTTP/2 frames
      return new HttpToHttp2ConnectionHandlerBuilder()
          .connection(connection)
          .frameListener(listener)
          .build();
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
        HttpRequest request = (HttpRequest) msg;
        URI uri = URI.create(request.uri());
        ServerEndpoint endpoint = ServerEndpoint.forPath(uri.getPath());
        ctx.write(controller(endpoint, () -> handle(request, uri, endpoint)));
      }
    }

    private static FullHttpResponse handle(HttpRequest request, URI uri, ServerEndpoint endpoint) {
      ByteBuf content;
      FullHttpResponse response;
      String streamId =
          request.headers().get(HttpConversionUtil.ExtensionHeaderNames.STREAM_ID.text());
      HttpVersion responseProtocol =
          (streamId != null) ? HttpVersion.valueOf("HTTP/2.0") : HTTP_1_1;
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

      // 3. Propagate the stream ID if present so HttpToHttp2ConnectionHandler knows which stream to
      // write to
      if (streamId != null) {
        response.headers().set(HttpConversionUtil.ExtensionHeaderNames.STREAM_ID.text(), streamId);
      }

      // 4. Handle connection keep-alive for HTTP/1.1
      boolean keepAlive = HttpUtil.isKeepAlive(request);
      if (streamId == null && keepAlive) {
        response.headers().set(HttpHeaderNames.CONNECTION, HttpHeaderValues.KEEP_ALIVE);
      }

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
