/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v3_8.client;

import io.opentelemetry.context.Scope;
import java.nio.channels.ClosedChannelException;
import org.jboss.netty.channel.ChannelHandlerContext;
import org.jboss.netty.channel.ChannelStateEvent;
import org.jboss.netty.channel.MessageEvent;
import org.jboss.netty.channel.SimpleChannelUpstreamHandler;
import org.jboss.netty.handler.codec.http.HttpResponse;

public class HttpClientResponseTracingHandler extends SimpleChannelUpstreamHandler {

  @Override
  public void messageReceived(ChannelHandlerContext ctx, MessageEvent msg) throws Exception {
    NettyClientRequestAndContexts requestAndContexts =
        NettyClientRequestAndContexts.get(ctx.getChannel());

    if (requestAndContexts == null) {
      super.messageReceived(ctx, msg);
      return;
    }

    if (msg.getMessage() instanceof HttpResponse) {
      requestAndContexts.end(ctx.getChannel(), (HttpResponse) msg.getMessage(), null);
    }

    // We want the callback in the scope of the parent, not the client span
    try (Scope ignored = requestAndContexts.parentContext().makeCurrent()) {
      super.messageReceived(ctx, msg);
    }
  }

  @Override
  public void channelClosed(ChannelHandlerContext ctx, ChannelStateEvent event) throws Exception {
    NettyClientRequestAndContexts requestAndContexts =
        NettyClientRequestAndContexts.get(ctx.getChannel());
    if (requestAndContexts == null) {
      super.channelClosed(ctx, event);
      return;
    }
    requestAndContexts.end(ctx.getChannel(), null, new ClosedChannelException());
    try (Scope ignored = requestAndContexts.parentContext().makeCurrent()) {
      super.channelClosed(ctx, event);
    }
  }
}
