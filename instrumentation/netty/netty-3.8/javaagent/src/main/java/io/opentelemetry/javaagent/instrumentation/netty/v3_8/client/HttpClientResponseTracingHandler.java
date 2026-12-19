/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v3_8.client;

import static io.opentelemetry.javaagent.instrumentation.netty.v3_8.client.NettyClientSingletons.instrumenter;

import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.netty.common.internal.NettyErrorHolder;
import java.nio.channels.ClosedChannelException;
import org.jboss.netty.channel.ChannelHandlerContext;
import org.jboss.netty.channel.ChannelStateEvent;
import org.jboss.netty.channel.ExceptionEvent;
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

    if (msg.getMessage() instanceof HttpResponse && requestAndContexts.remove()) {
      instrumenter()
          .end(
              requestAndContexts.context(),
              requestAndContexts.request(),
              (HttpResponse) msg.getMessage(),
              NettyErrorHolder.getOrDefault(requestAndContexts.context(), null));
    }

    // We want the callback in the scope of the parent, not the client span
    try (Scope ignored = requestAndContexts.parentContext().makeCurrent()) {
      super.messageReceived(ctx, msg);
    }
  }

  @Override
  public void exceptionCaught(ChannelHandlerContext ctx, ExceptionEvent event) throws Exception {
    NettyClientRequestAndContexts requestAndContexts =
        NettyClientRequestAndContexts.get(ctx.getChannel());
    if (requestAndContexts == null) {
      super.exceptionCaught(ctx, event);
      return;
    }
    end(requestAndContexts, event.getCause());
    try (Scope ignored = requestAndContexts.parentContext().makeCurrent()) {
      super.exceptionCaught(ctx, event);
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
    end(requestAndContexts, new ClosedChannelException());
    try (Scope ignored = requestAndContexts.parentContext().makeCurrent()) {
      super.channelClosed(ctx, event);
    }
  }

  private static void end(NettyClientRequestAndContexts requestAndContexts, Throwable error) {
    if (requestAndContexts.remove()) {
      instrumenter()
          .end(
              requestAndContexts.context(),
              requestAndContexts.request(),
              null,
              NettyErrorHolder.getOrDefault(requestAndContexts.context(), error));
    }
  }
}
