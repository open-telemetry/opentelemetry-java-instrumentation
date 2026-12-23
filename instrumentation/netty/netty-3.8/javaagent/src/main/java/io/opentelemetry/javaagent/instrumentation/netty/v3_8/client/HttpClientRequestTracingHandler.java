/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v3_8.client;

import static io.opentelemetry.javaagent.instrumentation.netty.v3_8.VirtualFieldHelper.CONNECTION_CONTEXT;
import static io.opentelemetry.javaagent.instrumentation.netty.v3_8.client.NettyClientSingletons.instrumenter;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.instrumentation.netty.v3_8.NettyConnectionContext;
import io.opentelemetry.javaagent.instrumentation.netty.v3_8.NettyRequest;
import org.jboss.netty.channel.ChannelFuture;
import org.jboss.netty.channel.ChannelHandlerContext;
import org.jboss.netty.channel.MessageEvent;
import org.jboss.netty.channel.SimpleChannelDownstreamHandler;
import org.jboss.netty.handler.codec.http.HttpRequest;

public class HttpClientRequestTracingHandler extends SimpleChannelDownstreamHandler {

  @Override
  public void writeRequested(ChannelHandlerContext ctx, MessageEvent event) throws Exception {
    Object message = event.getMessage();
    if (!(message instanceof HttpRequest)) {
      super.writeRequested(ctx, event);
      return;
    }

    Context parentContext = null;
    NettyConnectionContext connectionContext = CONNECTION_CONTEXT.get(ctx.getChannel());
    if (connectionContext != null) {
      parentContext = connectionContext.remove();
    }
    if (parentContext == null) {
      parentContext = Context.current();
    }

    NettyRequest request = NettyRequest.create((HttpRequest) message, ctx.getChannel());
    if (!instrumenter().shouldStart(parentContext, request)) {
      super.writeRequested(ctx, event);
      return;
    }

    Context context = instrumenter().start(parentContext, request);
    ChannelFuture writeFuture = event.getFuture();
    NettyClientRequestAndContexts requestAndContexts =
        NettyClientRequestAndContexts.create(parentContext, context, request, writeFuture);
    NettyClientRequestAndContexts.set(ctx.getChannel(), requestAndContexts);

    try (Scope ignored = context.makeCurrent()) {
      writeFuture.addListener(requestAndContexts::writeComplete);
      super.writeRequested(ctx, event);
    } catch (Throwable t) {
      requestAndContexts.end(ctx.getChannel(), null, t);
      throw t;
    }
    // span is ended normally in HttpClientResponseTracingHandler
  }
}
