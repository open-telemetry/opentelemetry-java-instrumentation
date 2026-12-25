/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.netty.common.v4_0.internal.client;

import static java.util.logging.Level.FINE;

import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.SocketAddress;
import java.util.logging.Logger;
import javax.annotation.Nullable;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
// inspired by reactor-netty SslProvider.SslReadHandler
public final class NettySslInstrumentationHandler extends ChannelDuplexHandler {

  private static final Logger logger =
      Logger.getLogger(NettySslInstrumentationHandler.class.getName());

  private static final ClassValue<HandshakeCompletionEvent> handshakeCompletionEvents =
      new ClassValue<HandshakeCompletionEvent>() {
        @Override
        @Nullable
        protected HandshakeCompletionEvent computeValue(Class<?> type) {
          Class<?> eventType;
          try {
            eventType =
                Class.forName(
                    "io.netty.handler.ssl.SslHandshakeCompletionEvent",
                    false,
                    type.getClassLoader());
          } catch (Throwable ignored) {
            return null;
          }

          MethodHandle getCause;
          try {
            getCause =
                MethodHandles.lookup()
                    .findVirtual(eventType, "cause", MethodType.methodType(Throwable.class));
          } catch (Throwable ignored) {
            getCause = null;
          }
          return new HandshakeCompletionEvent(eventType, getCause);
        }
      };

  // this is used elsewhere to manage the link between the underlying (user) handler and our handler
  // which is needed below so that we can unlink this handler when we remove it below
  private static final VirtualField<ChannelHandler, ChannelHandler> INSTRUMENTATION_HANDLER_FIELD =
      VirtualField.find(ChannelHandler.class, ChannelHandler.class);

  private final NettySslInstrumenter instrumenter;
  private final ChannelHandler realHandler;
  @Nullable private final HandshakeCompletionEvent handshakeCompletionEvent;
  @Nullable private Context parentContext;
  @Nullable private NettySslRequest request;
  @Nullable private Context context;

  public NettySslInstrumentationHandler(
      NettySslInstrumenter instrumenter, ChannelHandler realHandler) {
    this.instrumenter = instrumenter;
    this.realHandler = realHandler;
    handshakeCompletionEvent = handshakeCompletionEvents.get(realHandler.getClass());
  }

  @Override
  public void channelRegistered(ChannelHandlerContext ctx) throws Exception {
    // this should never happen at this point (since the handler is only registered when SSL classes
    // are on classpath); checking just to be extra safe
    if (handshakeCompletionEvent == null) {
      ctx.pipeline().remove(this);
      INSTRUMENTATION_HANDLER_FIELD.set(realHandler, null);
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
    if (handshakeCompletionEvent != null && handshakeCompletionEvent.type.isInstance(evt)) {
      if (ctx.pipeline().context(this) != null) {
        ctx.pipeline().remove(this);
        INSTRUMENTATION_HANDLER_FIELD.set(realHandler, null);
      }

      if (context != null && request != null) {
        instrumenter.end(context, request, handshakeCompletionEvent.getCause(evt));
      }
    }

    super.userEventTriggered(ctx, evt);
  }

  private static final class HandshakeCompletionEvent {

    private final Class<?> type;
    @Nullable private final MethodHandle getCause;

    private HandshakeCompletionEvent(Class<?> type, @Nullable MethodHandle getCause) {
      this.type = type;
      this.getCause = getCause;
    }

    @Nullable
    private Throwable getCause(Object evt) {
      if (getCause == null) {
        return null;
      }
      try {
        return (Throwable) getCause.invoke(evt);
      } catch (Throwable t) {
        logger.log(FINE, "Failed to get Netty SSL handshake failure", t);
        return null;
      }
    }
  }
}
