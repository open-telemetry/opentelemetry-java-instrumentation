/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v4_0.client;

import static io.opentelemetry.javaagent.instrumentation.netty.v4_0.client.NettyClientSingletons.instrumenter;

import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.util.Attribute;
import io.netty.util.AttributeKey;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.netty.common.v4_0.internal.NettyCommonRequest;
import io.opentelemetry.instrumentation.netty.common.v4_0.internal.PipelineTracingHandler;
import io.opentelemetry.javaagent.instrumentation.netty.v4_0.AttributeKeys;
import javax.annotation.Nullable;

public class HttpClientRequestTracingHandler extends ChannelOutboundHandlerAdapter
    implements PipelineTracingHandler {

  public static final AttributeKey<NettyCommonRequest> HTTP_CLIENT_REQUEST =
      AttributeKeys.attributeKey(AttributeKeys.class.getName() + ".http-client-request");

  @Nullable private ChannelHandler originalHandler;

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

    Attribute<Context> parentContextAttr = ctx.channel().attr(AttributeKeys.CLIENT_PARENT_CONTEXT);
    Attribute<Context> contextAttr = ctx.channel().attr(AttributeKeys.CLIENT_CONTEXT);
    Attribute<NettyCommonRequest> requestAttr = ctx.channel().attr(HTTP_CLIENT_REQUEST);

    Context context = instrumenter().start(parentContext, request);
    parentContextAttr.set(parentContext);
    contextAttr.set(context);
    requestAttr.set(request);

    try (Scope ignored = context.makeCurrent()) {
      super.write(ctx, msg, prm);
    } catch (Throwable t) {
      instrumenter().end(contextAttr.getAndRemove(), requestAttr.getAndRemove(), null, t);
      parentContextAttr.remove();
      throw t;
    }
    // span is ended normally in HttpClientResponseTracingHandler
  }

  @Override
  public void setOriginalHandler(ChannelHandler handler) {
    originalHandler = handler;
  }

  @Override
  @Nullable
  public ChannelHandler get() {
    return originalHandler;
  }
}
