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

  private static final VirtualField<Channel, NettyServerRequestAndContext> REQUEST_AND_CONTEXT =
      VirtualField.find(Channel.class, NettyServerRequestAndContext.class);

  @Nullable
  static NettyServerRequestAndContext get(Channel channel) {
    synchronized (channel) {
      return REQUEST_AND_CONTEXT.get(channel);
    }
  }

  static void set(Channel channel, NettyServerRequestAndContext requestAndContext) {
    synchronized (channel) {
      REQUEST_AND_CONTEXT.set(channel, requestAndContext);
    }
  }

  static NettyServerRequestAndContext create(NettyRequest request, Context context) {
    return new AutoValue_NettyServerRequestAndContext(request, context);
  }

  abstract NettyRequest request();

  abstract Context context();

  boolean remove() {
    Channel channel = request().channel();
    // Responses and upstream terminal events may run on different threads.
    synchronized (channel) {
      if (REQUEST_AND_CONTEXT.get(channel) != this) {
        return false;
      }
      REQUEST_AND_CONTEXT.set(channel, null);
      return true;
    }
  }
}
