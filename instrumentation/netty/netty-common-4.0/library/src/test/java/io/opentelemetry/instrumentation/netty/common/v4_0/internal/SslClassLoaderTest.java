/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.netty.common.v4_0.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPipeline;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.handler.ssl.SslHandler;
import io.netty.handler.ssl.SslHandshakeCompletionEvent;
import io.opentelemetry.instrumentation.netty.common.v4_0.internal.client.NettySslInstrumentationHandler;
import io.opentelemetry.instrumentation.netty.common.v4_0.internal.client.NettySslInstrumenter;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import org.junit.jupiter.api.Test;

class SslClassLoaderTest {

  @Test
  void resolvesSslHandlerThroughChannelLoader() throws ReflectiveOperationException, IOException {
    Channel channel = mock(Channel.class);
    ChannelPipeline pipeline = mock(ChannelPipeline.class);
    when(channel.pipeline()).thenReturn(pipeline);
    when(pipeline.get(SslHandler.class)).thenReturn(mock(SslHandler.class));
    NettyCommonRequest request = NettyCommonRequest.create(mock(HttpRequest.class), channel);

    try (URLClassLoader loader = newHelperClassLoader(HttpSchemeUtil.class)) {
      Method getScheme =
          loader
              .loadClass(HttpSchemeUtil.class.getName())
              .getMethod("getScheme", NettyCommonRequest.class);
      assertThat(getScheme.invoke(null, request)).isEqualTo("https");
      when(pipeline.get(SslHandler.class)).thenReturn(null);
      assertThat(getScheme.invoke(null, request)).isEqualTo("http");
    }
  }

  @Test
  void resolvesHandshakeEventThroughSslHandlerLoader()
      throws ReflectiveOperationException, IOException {
    ChannelHandlerContext ctx = mock(ChannelHandlerContext.class);
    ChannelPipeline pipeline = mock(ChannelPipeline.class);
    when(ctx.pipeline()).thenReturn(pipeline);

    try (URLClassLoader loader = newHelperClassLoader(NettySslInstrumentationHandler.class)) {
      Class<?> handlerClass = loader.loadClass(NettySslInstrumentationHandler.class.getName());
      ChannelHandler handler =
          (ChannelHandler)
              handlerClass
                  .getConstructor(NettySslInstrumenter.class, ChannelHandler.class)
                  .newInstance(mock(NettySslInstrumenter.class), mock(SslHandler.class));
      handlerClass
          .getMethod("userEventTriggered", ChannelHandlerContext.class, Object.class)
          .invoke(handler, ctx, SslHandshakeCompletionEvent.SUCCESS);

      verify(pipeline).context(handler);
    }
  }

  private static URLClassLoader newHelperClassLoader(Class<?> helperClass) {
    String helperName = helperClass.getName();
    URL helpers = helperClass.getProtectionDomain().getCodeSource().getLocation();
    return new URLClassLoader(new URL[] {helpers}, SslClassLoaderTest.class.getClassLoader()) {
      @Override
      protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        synchronized (getClassLoadingLock(name)) {
          if (name.startsWith("io.netty.handler.ssl.")) {
            throw new ClassNotFoundException(name);
          }
          if (name.equals(helperName) || name.startsWith(helperName + "$")) {
            Class<?> type = findLoadedClass(name);
            if (type == null) {
              type = findClass(name);
            }
            if (resolve) {
              resolveClass(type);
            }
            return type;
          }
          return super.loadClass(name, resolve);
        }
      }
    };
  }
}
