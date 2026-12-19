/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v3_8;

import com.google.auto.value.AutoValue;
import io.opentelemetry.javaagent.instrumentation.netty.v3_8.util.ChannelUtil;
import io.opentelemetry.javaagent.instrumentation.netty.v3_8.util.HttpSchemeUtil;
import java.net.SocketAddress;
import javax.annotation.Nullable;
import org.jboss.netty.channel.Channel;
import org.jboss.netty.handler.codec.http.HttpRequest;

@AutoValue
public abstract class NettyRequest {

  public static NettyRequest create(HttpRequest request, Channel channel) {
    return new AutoValue_NettyRequest(
        request,
        HttpSchemeUtil.getScheme(channel),
        ChannelUtil.getNetworkTransport(channel),
        channel.getRemoteAddress(),
        channel.getLocalAddress());
  }

  public abstract HttpRequest request();

  public abstract String scheme();

  @Nullable
  public abstract String networkTransport();

  @Nullable
  public abstract SocketAddress remoteAddress();

  @Nullable
  public abstract SocketAddress localAddress();
}
