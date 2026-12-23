/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v4_0.client;

import static io.opentelemetry.javaagent.instrumentation.netty.v4_0.client.NettyClientSingletons.instrumenter;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.handler.codec.http.HttpRequest;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.netty.common.v4_0.internal.NettyCommonRequest;

public class HttpClientRequestTracingHandler extends ChannelOutboundHandlerAdapter {

  @Override
  public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise prm) throws Exception {
    if (!(msg instanceof HttpRequest)) {
      super.write(ctx, msg, prm);
      return;
    }

    Context parentContext = Context.current();

    NettyCommonRequest request = NettyCommonRequest.create((HttpRequest) msg, ctx.channel());
    if (!instrumenter().shouldStart(parentContext, request)) {
      super.write(ctx, msg, prm);
      return;
    }

    // Netty 4.0 void promises reject listeners.
    ChannelPromise writePromise = prm == ctx.voidPromise() ? null : prm;
    Context context = instrumenter().start(parentContext, request);
    HttpClientRequestState state =
        new HttpClientRequestState(parentContext, context, request, writePromise);
    state.store();

    try (Scope ignored = context.makeCurrent()) {
      if (writePromise != null) {
        writePromise.addListener(future -> {
          if (!future.isSuccess()) {
            state.end(null, future.cause());
          }
        });
      }
      super.write(ctx, msg, prm);
    } catch (Throwable t) {
      state.end(null, t);
      throw t;
    }
    // span is ended normally in HttpClientResponseTracingHandler
  }
}
