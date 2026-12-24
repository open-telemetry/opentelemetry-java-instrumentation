/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.netty.common.v4_0.internal;

import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelPipeline;
import io.netty.handler.codec.http.HttpRequest;
import javax.annotation.Nullable;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class HttpSchemeUtil {

  // The HTTP codec depends on netty-handler, but the channel's transport module does not.
  @Nullable
  private static final Class<? extends ChannelHandler> CODEC_SSL_HANDLER_CLASS =
      getSslHandlerClass(HttpRequest.class.getClassLoader());

  @Nullable
  private static final Class<? extends ChannelHandler> HELPER_SSL_HANDLER_CLASS =
      HttpRequest.class.getClassLoader() == HttpSchemeUtil.class.getClassLoader()
          ? null
          : getSslHandlerClass(HttpSchemeUtil.class.getClassLoader());

  @Nullable
  private static Class<? extends ChannelHandler> getSslHandlerClass(
      @Nullable ClassLoader classLoader) {
    try {
      return Class.forName("io.netty.handler.ssl.SslHandler", false, classLoader)
          .asSubclass(ChannelHandler.class);
    } catch (ClassNotFoundException | ClassCastException | LinkageError ignored) {
      return null;
    }
  }

  public static String getScheme(NettyCommonRequest requestAndChannel) {
    return isHttps(requestAndChannel) ? "https" : "http";
  }

  private static boolean isHttps(NettyCommonRequest requestAndChannel) {
    if (CODEC_SSL_HANDLER_CLASS == null && HELPER_SSL_HANDLER_CLASS == null) {
      return false;
    }
    ChannelPipeline pipeline = requestAndChannel.getChannel().pipeline();
    if (CODEC_SSL_HANDLER_CLASS != null && pipeline.get(CODEC_SSL_HANDLER_CLASS) != null) {
      return true;
    }
    return HELPER_SSL_HANDLER_CLASS != null
        && HELPER_SSL_HANDLER_CLASS != CODEC_SSL_HANDLER_CLASS
        && pipeline.get(HELPER_SSL_HANDLER_CLASS) != null;
  }

  private HttpSchemeUtil() {}
}
