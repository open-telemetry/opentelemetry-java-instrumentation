/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v3_8;

import io.opentelemetry.instrumentation.api.util.VirtualField;
import org.jboss.netty.channel.Channel;

public class VirtualFieldHelper {

  public static final VirtualField<Channel, NettyConnectionContext> CONNECTION_CONTEXT =
      VirtualField.find(Channel.class, NettyConnectionContext.class);

  private static final VirtualField<Channel, Object> REQUEST_LOCK =
      VirtualField.find(Channel.class, Object.class, "requestLock");
  private static final Object requestLockInitialization = new Object();

  public static Object requestLock(Channel channel) {
    Object lock = REQUEST_LOCK.get(channel);
    if (lock != null) {
      return lock;
    }
    synchronized (requestLockInitialization) {
      lock = REQUEST_LOCK.get(channel);
      if (lock == null) {
        // The lock must not retain the channel when the virtual field uses weak-key storage.
        lock = new Object();
        REQUEST_LOCK.set(channel, lock);
      }
      return lock;
    }
  }

  private VirtualFieldHelper() {}
}
