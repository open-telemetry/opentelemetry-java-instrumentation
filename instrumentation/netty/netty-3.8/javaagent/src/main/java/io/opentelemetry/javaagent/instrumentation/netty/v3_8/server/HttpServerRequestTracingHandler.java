/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v3_8.server;

import static io.opentelemetry.javaagent.instrumentation.netty.v3_8.server.NettyServerSingletons.instrumenter;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.netty.common.internal.NettyErrorHolder;
import io.opentelemetry.javaagent.instrumentation.netty.v3_8.NettyRequest;
import org.jboss.netty.channel.ChannelHandlerContext;
import org.jboss.netty.channel.ChannelStateEvent;
import org.jboss.netty.channel.MessageEvent;
import org.jboss.netty.channel.SimpleChannelUpstreamHandler;
import org.jboss.netty.handler.codec.http.HttpRequest;

public class HttpServerRequestTracingHandler extends SimpleChannelUpstreamHandler {

  @Override
  public void messageReceived(ChannelHandlerContext ctx, MessageEvent event) throws Exception {
    Object message = event.getMessage();
    if (!(message instanceof HttpRequest)) {
      NettyServerRequestAndContext requestAndContext =
          NettyServerRequestAndContext.get(ctx.getChannel());
      if (requestAndContext == null) {
        super.messageReceived(ctx, event);
      } else {
        try (Scope ignored = requestAndContext.context().makeCurrent()) {
          super.messageReceived(ctx, event);
        }
      }
      return;
    }

    Context parentContext = Context.current();
    NettyRequest request = NettyRequest.create((HttpRequest) message, ctx.getChannel());
    if (!instrumenter().shouldStart(parentContext, request)) {
      super.messageReceived(ctx, event);
      return;
    }

    Context context = instrumenter().start(parentContext, request);
    NettyServerRequestAndContext requestAndContext =
        NettyServerRequestAndContext.create(request, context);
    NettyServerRequestAndContext.set(ctx.getChannel(), requestAndContext);

    try (Scope ignored = context.makeCurrent()) {
      super.messageReceived(ctx, event);
    } catch (Throwable t) {
      if (requestAndContext.remove(ctx.getChannel())) {
        instrumenter().end(context, request, null, t);
      }
      throw t;
    }
    // span is ended normally in HttpServerResponseTracingHandler
  }

  @Override
  public void channelClosed(ChannelHandlerContext ctx, ChannelStateEvent event) throws Exception {
    NettyServerRequestAndContext requestAndContext =
        NettyServerRequestAndContext.get(ctx.getChannel());
    if (requestAndContext != null && requestAndContext.remove(ctx.getChannel())) {
      instrumenter()
          .end(
              requestAndContext.context(),
              requestAndContext.request(),
              null,
              NettyErrorHolder.getOrDefault(requestAndContext.context(), null));
    }
    super.channelClosed(ctx, event);
  }
}
