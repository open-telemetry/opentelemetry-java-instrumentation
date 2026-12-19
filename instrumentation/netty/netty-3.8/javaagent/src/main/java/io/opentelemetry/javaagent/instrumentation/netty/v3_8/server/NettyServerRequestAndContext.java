/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v3_8.server;

import com.google.auto.value.AutoValue;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.instrumentation.netty.v3_8.NettyRequest;
import java.util.concurrent.atomic.AtomicReference;
import javax.annotation.Nullable;
import org.jboss.netty.channel.Channel;

@AutoValue
abstract class NettyServerRequestAndContext {

  private static final VirtualField<Channel, Slot> REQUEST_SLOT =
      VirtualField.find(Channel.class, Slot.class);
  private static final Object slotLock = new Object();

  @Nullable
  static NettyServerRequestAndContext get(Channel channel) {
    Slot slot = REQUEST_SLOT.get(channel);
    return slot == null ? null : slot.current.get();
  }

  static void set(Channel channel, NettyServerRequestAndContext requestAndContext) {
    getOrCreateSlot(channel).current.set(requestAndContext);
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

  static NettyServerRequestAndContext create(NettyRequest request, Context context) {
    return new AutoValue_NettyServerRequestAndContext(request, context);
  }

  abstract NettyRequest request();

  abstract Context context();

  boolean remove() {
    Slot slot = REQUEST_SLOT.get(request().channel());
    return slot != null && slot.current.compareAndSet(this, null);
  }

  private static final class Slot {
    private final AtomicReference<NettyServerRequestAndContext> current = new AtomicReference<>();
  }
}
