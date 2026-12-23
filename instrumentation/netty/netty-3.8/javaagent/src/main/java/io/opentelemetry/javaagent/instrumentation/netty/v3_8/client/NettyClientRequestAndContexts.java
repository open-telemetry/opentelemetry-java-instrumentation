/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v3_8.client;

import static io.opentelemetry.javaagent.instrumentation.netty.v3_8.client.NettyClientSingletons.instrumenter;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.instrumentation.netty.common.internal.NettyErrorHolder;
import io.opentelemetry.javaagent.instrumentation.netty.v3_8.NettyRequest;
import io.opentelemetry.javaagent.instrumentation.netty.v3_8.VirtualFieldHelper;
import java.lang.ref.WeakReference;
import java.nio.channels.ClosedChannelException;
import java.util.concurrent.CancellationException;
import javax.annotation.Nullable;
import org.jboss.netty.channel.Channel;
import org.jboss.netty.channel.ChannelFuture;
import org.jboss.netty.channel.ChannelHandlerContext;
import org.jboss.netty.channel.ChannelPipeline;
import org.jboss.netty.channel.LifeCycleAwareChannelHandler;
import org.jboss.netty.handler.codec.http.HttpResponse;

final class NettyClientRequestAndContexts {

  private static final VirtualField<Channel, NettyClientRequestAndContexts> REQUEST_STATE =
      VirtualField.find(Channel.class, NettyClientRequestAndContexts.class);

  private final Context parentContext;
  private final Context context;
  private final NettyRequest request;
  private final WeakReference<ChannelFuture> writeFuture;
  private boolean ended;
  private boolean retainCloseContext = true;

  NettyClientRequestAndContexts(
      Context parentContext, Context context, NettyRequest request, ChannelFuture writeFuture) {
    this.parentContext = parentContext;
    this.context = context;
    this.request = request;
    // The future holds the channel, which is the weak key in fallback virtual-field storage.
    this.writeFuture = new WeakReference<>(writeFuture);
  }

  @Nullable
  static NettyClientRequestAndContexts get(Channel channel) {
    return REQUEST_STATE.get(channel);
  }

  static void onWrite(
      Channel channel,
      ChannelFuture future,
      @Nullable NettyClientRequestAndContexts requestAndContexts) {
    WriteFailureCloseContext closeContext = WriteFailureCloseContext.get(channel);
    synchronized (VirtualFieldHelper.requestLock(channel)) {
      if (closeContext != null) {
        closeContext.parentContext = null;
      }
      if (requestAndContexts != null) {
        REQUEST_STATE.set(channel, requestAndContexts);
      } else {
        NettyClientRequestAndContexts current = REQUEST_STATE.get(channel);
        if (current != null && current.writeFuture.get() != future) {
          // A different HTTP write can reuse the channel even when it does not start a span.
          current.retainCloseContext = false;
        }
      }
    }
  }

  @Nullable
  static Context onClose(
      Channel channel, @Nullable NettyClientRequestAndContexts codecCloseRequest) {
    WriteFailureCloseContext closeContext = WriteFailureCloseContext.get(channel);
    NettyClientRequestAndContexts current;
    Context parent;
    synchronized (VirtualFieldHelper.requestLock(channel)) {
      current = REQUEST_STATE.get(channel);
      if (current != null) {
        // A concurrent write completion must not leave a handoff after this close consumes it.
        REQUEST_STATE.set(channel, null);
        parent = current.parentContext;
      } else {
        parent = closeContext == null ? null : closeContext.parentContext;
      }
      if (closeContext != null) {
        closeContext.closed = true;
        closeContext.parentContext = null;
      }
    }
    if (current != null && current != codecCloseRequest) {
      current.endOnClose(channel, null);
    }
    return parent;
  }

  Context parentContext() {
    return parentContext;
  }

  void writeComplete(ChannelFuture future) {
    if (!future.isSuccess()) {
      Channel channel = future.getChannel();
      end(channel, null, writeError(future), WriteFailureCloseContext.get(channel));
    }
  }

  void endOnClose(Channel channel, @Nullable Throwable closeError) {
    // An earlier write listener can close the channel before writeComplete runs.
    ChannelFuture future = writeFuture.get();
    Throwable writeError = future == null ? null : writeError(future);
    Throwable error = writeError != null ? writeError : closeError;
    end(channel, null, error != null ? error : new ClosedChannelException());
  }

  @Nullable
  private static Throwable writeError(ChannelFuture future) {
    return future.isCancelled() ? new CancellationException() : future.getCause();
  }

  void end(Channel channel, @Nullable HttpResponse response, @Nullable Throwable error) {
    end(channel, response, error, null);
  }

  private void end(
      Channel channel,
      @Nullable HttpResponse response,
      @Nullable Throwable error,
      @Nullable WriteFailureCloseContext closeContext) {
    if (claimEnd(channel, closeContext)) {
      instrumenter().end(context, request, response, NettyErrorHolder.getOrDefault(context, error));
    }
  }

  private boolean claimEnd(Channel channel, @Nullable WriteFailureCloseContext closeContext) {
    synchronized (VirtualFieldHelper.requestLock(channel)) {
      if (ended) {
        return false;
      }
      ended = true;
      if (REQUEST_STATE.get(channel) == this) {
        REQUEST_STATE.set(channel, null);
        if (closeContext != null && !closeContext.closed && retainCloseContext) {
          closeContext.parentContext = parentContext;
        }
      }
      return true;
    }
  }

  interface CloseContextHandler extends LifeCycleAwareChannelHandler {
    @Override
    default void beforeAdd(ChannelHandlerContext ctx) {
      ctx.setAttachment(new WriteFailureCloseContext());
    }

    @Override
    default void afterAdd(ChannelHandlerContext ctx) {}

    @Override
    default void beforeRemove(ChannelHandlerContext ctx) {}

    @Override
    default void afterRemove(ChannelHandlerContext ctx) {}
  }

  // A failed write leaves its caller context for channel close, and the next HTTP write clears it.
  // The pipeline owns the context so it cannot pin the channel via virtual-field fallback.
  private static final class WriteFailureCloseContext {
    @Nullable private Context parentContext;
    private boolean closed;

    @Nullable
    private static WriteFailureCloseContext get(Channel channel) {
      ChannelPipeline pipeline = channel.getPipeline();
      ChannelHandlerContext ctx = pipeline.getContext(HttpClientTracingHandler.class.getName());
      if (ctx == null) {
        ctx = pipeline.getContext(HttpClientResponseTracingHandler.class.getName());
      }
      return ctx == null ? null : (WriteFailureCloseContext) ctx.getAttachment();
    }
  }
}
