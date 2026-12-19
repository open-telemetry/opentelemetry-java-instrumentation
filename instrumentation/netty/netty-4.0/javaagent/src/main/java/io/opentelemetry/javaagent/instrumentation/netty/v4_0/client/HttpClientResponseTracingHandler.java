/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v4_0.client;

import static io.opentelemetry.javaagent.instrumentation.netty.v4_0.client.HttpClientRequestTracingHandler.HTTP_CLIENT_REQUEST;
import static io.opentelemetry.javaagent.instrumentation.netty.v4_0.client.NettyClientSingletons.instrumenter;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpResponse;
import io.netty.handler.codec.http.LastHttpContent;
import io.netty.util.AttributeKey;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.netty.common.v4_0.internal.NettyCommonRequest;
import io.opentelemetry.javaagent.instrumentation.netty.v4_0.AttributeKeys;
import java.nio.channels.ClosedChannelException;
import javax.annotation.Nullable;

public class HttpClientResponseTracingHandler extends ChannelInboundHandlerAdapter {

  private static final AttributeKey<HttpResponse> HTTP_CLIENT_RESPONSE =
      AttributeKeys.attributeKey(AttributeKeys.class.getName() + ".http-client-response");

  @Override
  public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
    Context context = ctx.channel().attr(AttributeKeys.CLIENT_CONTEXT).get();
    if (context == null) {
      super.channelRead(ctx, msg);
      return;
    }

    Context parentContext = ctx.channel().attr(AttributeKeys.CLIENT_PARENT_CONTEXT).get();

    if (msg instanceof FullHttpResponse) {
      end(ctx.channel(), (HttpResponse) msg, null);
    } else if (msg instanceof HttpResponse) {
      // Headers before body have been received, store them to use when finishing the span.
      ctx.channel().attr(HTTP_CLIENT_RESPONSE).set((HttpResponse) msg);
    } else if (msg instanceof LastHttpContent) {
      // Not a FullHttpResponse so this is content that has been received after headers.
      // Finish the span using what we stored in attrs.
      end(ctx.channel(), null, null);
    }

    // We want the callback in the scope of the parent, not the client span
    if (parentContext != null) {
      try (Scope ignored = parentContext.makeCurrent()) {
        super.channelRead(ctx, msg);
      }
    } else {
      super.channelRead(ctx, msg);
    }
  }

  @Override
  public void channelInactive(ChannelHandlerContext ctx) throws Exception {
    Context parentContext = ctx.channel().attr(AttributeKeys.CLIENT_PARENT_CONTEXT).get();
    end(ctx.channel(), null, new ClosedChannelException());
    if (parentContext != null) {
      try (Scope ignored = parentContext.makeCurrent()) {
        super.channelInactive(ctx);
      }
    } else {
      super.channelInactive(ctx);
    }
  }

  public static void end(
      Channel channel, @Nullable HttpResponse response, @Nullable Throwable error) {
    Context context = channel.attr(AttributeKeys.CLIENT_CONTEXT).getAndRemove();
    NettyCommonRequest request = channel.attr(HTTP_CLIENT_REQUEST).getAndRemove();
    HttpResponse partialResponse = channel.attr(HTTP_CLIENT_RESPONSE).getAndRemove();
    channel.attr(AttributeKeys.CLIENT_PARENT_CONTEXT).remove();
    if (context != null) {
      instrumenter().end(context, request, response != null ? response : partialResponse, error);
    }
  }
}
