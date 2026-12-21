/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.netty.common.v4_0.internal.client;

import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.instrumentation.netty.common.v4_0.internal.PipelineTracingHandler;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.SocketAddress;
import javax.annotation.Nullable;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
// inspired by reactor-netty SslProvider.SslReadHandler
public final class NettySslInstrumentationHandler extends ChannelDuplexHandler
    implements PipelineTracingHandler {

  @Nullable private static final Class<?> SSL_HANDSHAKE_COMPLETION_EVENT;
  @Nullable private static final MethodHandle GET_CAUSE;

  private static final VirtualField<ChannelHandler, String> TRACING_HANDLER_NAME =
      VirtualField.find(ChannelHandler.class, String.class, "nettyTracingHandlerName");

  static {
    Class<?> sslHandshakeCompletionEvent = null;
    MethodHandle getCause = null;
    try {
      sslHandshakeCompletionEvent =
          Class.forName(
              "io.netty.handler.ssl.SslHandshakeCompletionEvent",
              false,
              NettySslInstrumentationHandler.class.getClassLoader());
      getCause =
          MethodHandles.lookup()
              .findVirtual(
                  sslHandshakeCompletionEvent, "cause", MethodType.methodType(Throwable.class));
    } catch (Throwable ignored) {
      // no SSL classes on classpath
    }
    SSL_HANDSHAKE_COMPLETION_EVENT = sslHandshakeCompletionEvent;
    GET_CAUSE = getCause;
  }

  private final NettySslInstrumenter instrumenter;
  @Nullable private ChannelHandler originalHandler;
  @Nullable private Context parentContext;
  @Nullable private NettySslRequest request;
  @Nullable private Context context;

  public NettySslInstrumentationHandler(NettySslInstrumenter instrumenter) {
    this.instrumenter = instrumenter;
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

  @Override
  public void channelRegistered(ChannelHandlerContext ctx) throws Exception {
    // this should never happen at this point (since the handler is only registered when SSL classes
    // are on classpath); checking just to be extra safe
    if (SSL_HANDSHAKE_COMPLETION_EVENT == null) {
      removeSelf(ctx);
      super.channelRegistered(ctx);
      return;
    }

    // remember the parent context from the time of channel registration;
    // this happens inside Bootstrap#connect()
    parentContext = Context.current();
    super.channelRegistered(ctx);
  }

  @Override
  public void connect(
      ChannelHandlerContext ctx,
      SocketAddress remoteAddress,
      SocketAddress localAddress,
      ChannelPromise promise)
      throws Exception {

    // netty SslHandler starts the handshake after it receives the channelActive() signal; this
    // happens just after the connection is established
    // this makes connect() promise a good place to start the SSL handshake span
    promise.addListener(future -> {
      // there won't be any SSL handshake if the channel fails to connect
      // give up when channelRegistered wasn't called and parentContext is null
      if (!future.isSuccess() || parentContext == null) {
        return;
      }
      request = NettySslRequest.create(ctx.channel());
      if (instrumenter.shouldStart(parentContext, request)) {
        context = instrumenter.start(parentContext, request);
      }
    });
    super.connect(ctx, remoteAddress, localAddress, promise);
  }

  @Override
  public void userEventTriggered(ChannelHandlerContext ctx, Object evt) throws Exception {
    Class<?> sslHandshakeCompletionEvent = SSL_HANDSHAKE_COMPLETION_EVENT;
    if (sslHandshakeCompletionEvent != null && sslHandshakeCompletionEvent.isInstance(evt)) {
      if (ctx.pipeline().context(this) != null) {
        removeSelf(ctx);
      }

      if (context != null && request != null) {
        instrumenter.end(context, request, getCause(evt));
      }
    }

    super.userEventTriggered(ctx, evt);
  }

  private void removeSelf(ChannelHandlerContext ctx) {
    ctx.pipeline().remove(this);
    if (originalHandler != null) {
      TRACING_HANDLER_NAME.set(originalHandler, null);
    }
  }

  @Nullable
  private static Throwable getCause(Object evt) {
    MethodHandle getCause = GET_CAUSE;
    if (getCause == null) {
      return null;
    }
    try {
      return (Throwable) getCause.invoke(evt);
    } catch (Throwable ignored) {
      // should not ever happen
      return null;
    }
  }
}
