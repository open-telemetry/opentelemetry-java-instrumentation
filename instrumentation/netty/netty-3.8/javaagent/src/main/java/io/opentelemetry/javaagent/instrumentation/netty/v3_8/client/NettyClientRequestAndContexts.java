/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v3_8.client;

import static io.opentelemetry.javaagent.instrumentation.netty.v3_8.client.NettyClientSingletons.instrumenter;

import com.google.auto.value.AutoValue;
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
import org.jboss.netty.handler.codec.http.HttpResponse;

@AutoValue
abstract class NettyClientRequestAndContexts {

  private static final VirtualField<Channel, NettyClientRequestAndContexts> REQUEST_STATE =
      VirtualField.find(Channel.class, NettyClientRequestAndContexts.class);

  @Nullable
  static NettyClientRequestAndContexts get(Channel channel) {
    return REQUEST_STATE.get(channel);
  }

  static void set(Channel channel, NettyClientRequestAndContexts requestAndContexts) {
    synchronized (VirtualFieldHelper.requestLock(channel)) {
      REQUEST_STATE.set(channel, requestAndContexts);
    }
  }

  static NettyClientRequestAndContexts create(
      Context parentContext, Context context, NettyRequest request, ChannelFuture writeFuture) {
    // The future holds the channel, which is the weak key in fallback virtual-field storage.
    return new AutoValue_NettyClientRequestAndContexts(
        parentContext, context, request, new WeakReference<>(writeFuture));
  }

  abstract Context parentContext();

  abstract Context context();

  abstract NettyRequest request();

  abstract WeakReference<ChannelFuture> writeFuture();

  void writeComplete(ChannelFuture future) {
    if (!future.isSuccess()) {
      Throwable error = future.isCancelled() ? new CancellationException() : future.getCause();
      end(future.getChannel(), null, error);
    }
  }

  void endOnClose(Channel channel, @Nullable Throwable closeError) {
    // An earlier write listener can close the channel before writeComplete runs.
    ChannelFuture future = writeFuture().get();
    Throwable writeError = future == null ? null : future.getCause();
    Throwable error = writeError != null ? writeError : closeError;
    end(channel, null, error != null ? error : new ClosedChannelException());
  }

  void end(Channel channel, @Nullable HttpResponse response, @Nullable Throwable error) {
    if (remove(channel)) {
      instrumenter()
          .end(context(), request(), response, NettyErrorHolder.getOrDefault(context(), error));
    }
  }

  private boolean remove(Channel channel) {
    synchronized (VirtualFieldHelper.requestLock(channel)) {
      if (REQUEST_STATE.get(channel) != this) {
        return false;
      }
      REQUEST_STATE.set(channel, null);
      return true;
    }
  }
}
