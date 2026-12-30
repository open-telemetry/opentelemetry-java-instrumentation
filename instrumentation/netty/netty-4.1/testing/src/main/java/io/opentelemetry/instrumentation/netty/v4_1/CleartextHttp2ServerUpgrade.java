/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.netty.v4_1;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.ByteToMessageDecoder;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.codec.http.HttpServerUpgradeHandler;
import io.netty.handler.codec.http2.Http2CodecUtil;
import io.netty.util.internal.ObjectUtil;
import java.util.List;

public class CleartextHttp2ServerUpgrade extends ByteToMessageDecoder {
  private static final ByteBuf CONNECTION_PREFACE =
      Unpooled.unreleasableBuffer(Http2CodecUtil.connectionPrefaceBuf()).asReadOnly();
  private final HttpServerCodec httpServerCodec;
  private final HttpServerUpgradeHandler httpServerUpgradeHandler;
  private final ChannelHandler http2ServerHandler;

  public CleartextHttp2ServerUpgrade(
      HttpServerCodec httpServerCodec,
      HttpServerUpgradeHandler httpServerUpgradeHandler,
      ChannelHandler http2ServerHandler) {
    this.httpServerCodec = ObjectUtil.checkNotNull(httpServerCodec, "httpServerCodec");
    this.httpServerUpgradeHandler =
        ObjectUtil.checkNotNull(httpServerUpgradeHandler, "httpServerUpgradeHandler");
    this.http2ServerHandler = ObjectUtil.checkNotNull(http2ServerHandler, "http2ServerHandler");
  }

  @Override
  public void handlerAdded(ChannelHandlerContext ctx) {
    ctx.pipeline()
        .addAfter(ctx.name(), null, this.httpServerUpgradeHandler)
        .addAfter(ctx.name(), null, this.httpServerCodec);
  }

  @Override
  protected void decode(ChannelHandlerContext ctx, ByteBuf in, List<Object> out) throws Exception {
    int prefaceLength = CONNECTION_PREFACE.readableBytes();
    int bytesRead = Math.min(in.readableBytes(), prefaceLength);
    if (!ByteBufUtil.equals(
        CONNECTION_PREFACE, CONNECTION_PREFACE.readerIndex(), in, in.readerIndex(), bytesRead)) {
      ctx.pipeline().remove(this);
    } else if (bytesRead == prefaceLength) {
      ctx.pipeline().remove(this.httpServerCodec).remove(this.httpServerUpgradeHandler);
      ctx.pipeline().addAfter(ctx.name(), null, this.http2ServerHandler);
      ctx.pipeline().remove(this);
    }
  }
}
