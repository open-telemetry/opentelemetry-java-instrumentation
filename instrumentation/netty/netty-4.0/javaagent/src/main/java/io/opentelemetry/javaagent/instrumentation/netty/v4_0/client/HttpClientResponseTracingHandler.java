/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v4_0.client;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpClientCodec;
import io.netty.handler.codec.http.HttpResponse;
import io.netty.handler.codec.http.LastHttpContent;
import io.netty.util.concurrent.EventExecutor;
import io.opentelemetry.context.Scope;
import java.nio.channels.ClosedChannelException;
import javax.annotation.Nullable;

public class HttpClientResponseTracingHandler extends ChannelInboundHandlerAdapter {

  @Nullable private final HttpClientCodec codec;

  public HttpClientResponseTracingHandler() {
    this(null);
  }

  HttpClientResponseTracingHandler(@Nullable HttpClientCodec codec) {
    this.codec = codec;
  }

  @Override
  public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
    HttpClientRequestState state = HttpClientRequestState.get(ctx.channel());
    if (state == null) {
      super.channelRead(ctx, msg);
      return;
    }

    if (msg instanceof FullHttpResponse) {
      state.endIfCurrent((HttpResponse) msg, null);
    } else if (msg instanceof HttpResponse) {
      // Headers before body have been received, store them to use when finishing the span.
      state.setPartialResponse((HttpResponse) msg);
    } else if (msg instanceof LastHttpContent) {
      state.endIfCurrent(null, null);
    }

    // We want the callback in the scope of the parent, not the client span
    try (Scope ignored = state.parentContext().makeCurrent()) {
      super.channelRead(ctx, msg);
    }
  }

  @Override
  public void channelInactive(ChannelHandlerContext ctx) throws Exception {
    HttpClientRequestState state = HttpClientRequestState.get(ctx.channel());
    if (state == null) {
      super.channelInactive(ctx);
      return;
    }

    ChannelHandlerContext codecContext = codec == null ? null : ctx.pipeline().context(codec);
    try (Scope ignored = state.parentContext().makeCurrent()) {
      super.channelInactive(ctx);
    } finally {
      EventExecutor tracingExecutor = ctx.executor();
      Runnable finish = () -> state.endIfCurrent(null, new ClosedChannelException());
      if (codecContext != null && codecContext.executor() != tracingExecutor) {
        // The codec reports missing responses after forwarding channelInactive.
        codecContext.executor().execute(() -> tracingExecutor.execute(finish));
      } else {
        tracingExecutor.execute(finish);
      }
    }
  }
}
