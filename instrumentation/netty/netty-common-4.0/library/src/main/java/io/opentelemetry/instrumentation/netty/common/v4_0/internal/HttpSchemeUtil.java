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

  private static final ClassValue<Class<? extends ChannelHandler>> sslHandlerClasses =
      new ClassValue<Class<? extends ChannelHandler>>() {
        @Override
        @Nullable
        protected Class<? extends ChannelHandler> computeValue(Class<?> type) {
          return getSslHandlerClass(type.getClassLoader());
        }
      };

  @Nullable
  private static Class<? extends ChannelHandler> getSslHandlerClass(
      @Nullable ClassLoader classLoader) {
    try {
      return Class.forName("io.netty.handler.ssl.SslHandler", false, classLoader)
          .asSubclass(ChannelHandler.class);
    } catch (ClassNotFoundException ignored) {
      return null;
    }
  }

  public static String getScheme(NettyCommonRequest requestAndChannel) {
    return isHttps(requestAndChannel) ? "https" : "http";
  }

  private static boolean isHttps(NettyCommonRequest requestAndChannel) {
    Channel channel = requestAndChannel.getChannel();
    Class<? extends ChannelHandler> sslHandlerClass = sslHandlerClasses.get(channel.getClass());
    return sslHandlerClass != null && channel.pipeline().get(sslHandlerClass) != null;
  }

  private HttpSchemeUtil() {}
}
