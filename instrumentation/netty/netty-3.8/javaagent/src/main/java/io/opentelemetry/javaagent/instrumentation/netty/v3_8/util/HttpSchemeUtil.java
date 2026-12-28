/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v3_8.util;

import javax.annotation.Nullable;
import org.jboss.netty.channel.Channel;
import org.jboss.netty.channel.ChannelHandler;

public class HttpSchemeUtil {

  @Nullable
  private static final Class<? extends ChannelHandler> sslHandlerClass = getSslHandlerClass();

  @Nullable
  private static Class<? extends ChannelHandler> getSslHandlerClass() {
    try {
      return Class.forName(
              "org.jboss.netty.handler.ssl.SslHandler",
              false,
              HttpSchemeUtil.class.getClassLoader())
          .asSubclass(ChannelHandler.class);
    } catch (ClassNotFoundException ignored) {
      return null;
    }
  }

  public static String getScheme(Channel channel) {
    return isHttps(channel) ? "https" : "http";
  }

  private static boolean isHttps(Channel channel) {
    return sslHandlerClass != null && channel.getPipeline().get(sslHandlerClass) != null;
  }

  private HttpSchemeUtil() {}
}
