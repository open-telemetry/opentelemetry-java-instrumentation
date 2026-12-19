/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v3_8.client;

import com.google.auto.value.AutoValue;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.instrumentation.netty.v3_8.NettyRequest;
import javax.annotation.Nullable;
import org.jboss.netty.channel.Channel;

@AutoValue
abstract class NettyClientRequestAndContexts {

  private static final VirtualField<Channel, NettyClientRequestAndContexts> REQUEST_AND_CONTEXTS =
      VirtualField.find(Channel.class, NettyClientRequestAndContexts.class);

  @Nullable
  static NettyClientRequestAndContexts get(Channel channel) {
    synchronized (channel) {
      return REQUEST_AND_CONTEXTS.get(channel);
    }
  }

  static void set(Channel channel, NettyClientRequestAndContexts requestAndContexts) {
    synchronized (channel) {
      REQUEST_AND_CONTEXTS.set(channel, requestAndContexts);
    }
  }

  public static NettyClientRequestAndContexts create(
      Context parentContext, Context context, NettyRequest request) {
    return new AutoValue_NettyClientRequestAndContexts(parentContext, context, request);
  }

  abstract Context parentContext();

  abstract Context context();

  abstract NettyRequest request();

  boolean remove() {
    Channel channel = request().channel();
    // Writes and upstream terminal events may run on different threads.
    synchronized (channel) {
      if (REQUEST_AND_CONTEXTS.get(channel) != this) {
        return false;
      }
      REQUEST_AND_CONTEXTS.set(channel, null);
      return true;
    }
  }
}
