/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.netty.common.v4_0.internal;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import javax.annotation.Nullable;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class HttpSchemeUtil {

  @Nullable
  private static final Class<? extends ChannelHandler> SSL_HANDLER_CLASS = getSslHandlerClass();

  @Nullable
  private static Class<? extends ChannelHandler> getSslHandlerClass() {
    try {
      return Class.forName(
              "io.netty.handler.ssl.SslHandler", false, HttpSchemeUtil.class.getClassLoader())
          .asSubclass(ChannelHandler.class);
    } catch (ClassNotFoundException ignored) {
      return null;
    }
  }

  public static String getScheme(NettyCommonRequest requestAndChannel) {
    return isHttps(requestAndChannel) ? "https" : "http";
  }

  private static boolean isHttps(NettyCommonRequest requestAndChannel) {
    if (SSL_HANDLER_CLASS == null) {
      return false;
    }

    Channel channel = requestAndChannel.getChannel();
    if (channel.pipeline().get(SSL_HANDLER_CLASS) != null) {
      return true;
    } else {
      // SSL for http/2 is handled in parent pipeline
      Channel parent = channel.parent();
      return parent != null && parent.pipeline().get(SSL_HANDLER_CLASS) != null;
    }
  }

  private HttpSchemeUtil() {}
}
