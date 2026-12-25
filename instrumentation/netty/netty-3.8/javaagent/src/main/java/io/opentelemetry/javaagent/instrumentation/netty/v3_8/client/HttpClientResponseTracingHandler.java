/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v3_8.client;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;
import io.opentelemetry.javaagent.instrumentation.netty.v3_8.client.NettyClientRequestAndContexts.CloseContextHandler;
import javax.annotation.Nullable;
import org.jboss.netty.channel.ChannelHandlerContext;
import org.jboss.netty.channel.ChannelStateEvent;
import org.jboss.netty.channel.MessageEvent;
import org.jboss.netty.channel.SimpleChannelUpstreamHandler;
import org.jboss.netty.handler.codec.http.HttpResponse;

public class HttpClientResponseTracingHandler extends SimpleChannelUpstreamHandler
    implements CloseContextHandler {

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
    Context parentContext =
        NettyClientRequestAndContexts.onClose(ctx.getChannel(), CodecClose.pendingRequest(event));
    if (parentContext == null) {
      super.channelClosed(ctx, event);
      return;
    }
    try (Scope ignored = parentContext.makeCurrent()) {
      super.channelClosed(ctx, event);
    }
  }

  // HttpClientCodec can report a missing response after forwarding channelClosed.
  static final class CodecClose {
    private static final ScopedThreadValue<CodecClose> current = new ScopedThreadValue<>();

    private final ChannelStateEvent event;
    private final NettyClientRequestAndContexts request;
    @Nullable private CodecClose previous;

    private CodecClose(ChannelStateEvent event, NettyClientRequestAndContexts request) {
      this.event = event;
      this.request = request;
    }

    @Nullable
    static CodecClose start(ChannelStateEvent event) {
      NettyClientRequestAndContexts request = NettyClientRequestAndContexts.get(event.getChannel());
      if (request == null) {
        return null;
      }
      CodecClose close = new CodecClose(event, request);
      close.previous = current.set(close);
      return close;
    }

    @Nullable
    static NettyClientRequestAndContexts pendingRequest(ChannelStateEvent event) {
      CodecClose close = current.get();
      return close != null && close.event == event ? close.request : null;
    }

    void end(@Nullable Throwable throwable) {
      current.restore(previous);
      request.endOnClose(event.getChannel(), throwable);
    }
  }
}
