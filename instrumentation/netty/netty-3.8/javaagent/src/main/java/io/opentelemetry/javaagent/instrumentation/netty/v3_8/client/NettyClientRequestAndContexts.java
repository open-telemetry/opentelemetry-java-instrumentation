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
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicReference;
import javax.annotation.Nullable;
import org.jboss.netty.channel.Channel;
import org.jboss.netty.channel.ChannelFuture;
import org.jboss.netty.handler.codec.http.HttpResponse;

@AutoValue
abstract class NettyClientRequestAndContexts {

  private static final VirtualField<Channel, Slot> REQUEST_SLOT =
      VirtualField.find(Channel.class, Slot.class);
  private static final Object slotLock = new Object();

  @Nullable
  static NettyClientRequestAndContexts get(Channel channel) {
    Slot slot = REQUEST_SLOT.get(channel);
    return slot == null ? null : slot.current.get();
  }

  static void set(Channel channel, NettyClientRequestAndContexts requestAndContexts) {
    getOrCreateSlot(channel).current.set(requestAndContexts);
  }

  private static Slot getOrCreateSlot(Channel channel) {
    Slot slot = REQUEST_SLOT.get(channel);
    if (slot != null) {
      return slot;
    }
    synchronized (slotLock) {
      slot = REQUEST_SLOT.get(channel);
      if (slot == null) {
        slot = new Slot();
        REQUEST_SLOT.set(channel, slot);
      }
      return slot;
    }
  }

  static NettyClientRequestAndContexts create(
      Context parentContext, Context context, NettyRequest request) {
    return new AutoValue_NettyClientRequestAndContexts(parentContext, context, request);
  }

  abstract Context parentContext();

  abstract Context context();

  abstract NettyRequest request();

  void writeComplete(ChannelFuture future) {
    if (!future.isSuccess()) {
      Throwable error = future.isCancelled() ? new CancellationException() : future.getCause();
      end(null, error);
    }
  }

  void end(@Nullable HttpResponse response, @Nullable Throwable error) {
    Slot slot = REQUEST_SLOT.get(request().channel());
    if (slot != null && slot.current.compareAndSet(this, null)) {
      instrumenter()
          .end(context(), request(), response, NettyErrorHolder.getOrDefault(context(), error));
    }
  }

  private static final class Slot {
    private final AtomicReference<NettyClientRequestAndContexts> current = new AtomicReference<>();
  }
}
