/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v3_8.server;

import com.google.auto.value.AutoValue;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.instrumentation.netty.v3_8.NettyRequest;
import javax.annotation.Nullable;
import org.jboss.netty.channel.Channel;

@AutoValue
abstract class NettyServerRequestAndContext {

  private static final VirtualField<Channel, NettyServerRequestAndContext> REQUEST_STATE =
      VirtualField.find(Channel.class, NettyServerRequestAndContext.class);
  private static final Object requestLock = new Object();

  @Nullable
  static NettyServerRequestAndContext get(Channel channel) {
    return REQUEST_STATE.get(channel);
  }

  static void set(Channel channel, NettyServerRequestAndContext requestAndContext) {
    synchronized (requestLock) {
      REQUEST_STATE.set(channel, requestAndContext);
    }
  }

  static NettyServerRequestAndContext create(NettyRequest request, Context context) {
    return new AutoValue_NettyServerRequestAndContext(request, context);
  }

  abstract NettyRequest request();

  abstract Context context();

  boolean remove() {
    Channel channel = request().channel();
    synchronized (requestLock) {
      if (REQUEST_STATE.get(channel) != this) {
        return false;
      }
      REQUEST_STATE.set(channel, null);
      return true;
    }
  }
}
