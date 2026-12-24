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
import io.netty.channel.local.LocalChannel;
import io.netty.handler.codec.ByteToMessageDecoder;
import io.netty.handler.codec.http.DefaultHttpRequest;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.handler.ssl.SslHandler;
import io.netty.handler.ssl.SslHandshakeCompletionEvent;
import io.opentelemetry.instrumentation.netty.common.v4_0.internal.client.NettySslInstrumentationHandler;
import io.opentelemetry.instrumentation.netty.common.v4_0.internal.client.NettySslInstrumenter;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.security.NoSuchAlgorithmException;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import org.junit.jupiter.api.Test;

class SslClassLoaderTest {

  @Test
  void resolvesSslHandlerThroughHttpCodecLoader()
      throws ReflectiveOperationException, IOException, NoSuchAlgorithmException {
    String helperPackage = HttpSchemeUtil.class.getPackage().getName() + ".";
    ClassLoader sharedDependencies =
        new ClassLoader(getClass().getClassLoader()) {
          @Override
          protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (name.startsWith("io.netty.channel.")
                || name.startsWith("io.netty.handler.")
                || name.startsWith(helperPackage)) {
              throw new ClassNotFoundException(name);
            }
            return super.loadClass(name, resolve);
          }
        };
    try (URLClassLoader transportLoader =
            new URLClassLoader(new URL[] {locationOf(Channel.class)}, sharedDependencies);
        URLClassLoader codecLoader =
            new URLClassLoader(
                new URL[] {
                  locationOf(HttpRequest.class),
                  locationOf(ByteToMessageDecoder.class),
                  locationOf(SslHandler.class)
                },
                transportLoader);
        URLClassLoader helperLoader =
            new URLClassLoader(new URL[] {locationOf(HttpSchemeUtil.class)}, transportLoader) {
              @Override
              protected Class<?> loadClass(String name, boolean resolve)
                  throws ClassNotFoundException {
                // The helper imports the HTTP codec package, not the SSL implementation.
                if (name.startsWith("io.netty.handler.codec.http.")) {
                  return codecLoader.loadClass(name);
                }
                return super.loadClass(name, resolve);
              }
            }) {
      Class<?> channelType = transportLoader.loadClass(Channel.class.getName());
      Object channel =
          transportLoader.loadClass(LocalChannel.class.getName()).getConstructor().newInstance();
      Class<?> versionType = codecLoader.loadClass(HttpVersion.class.getName());
      Class<?> methodType = codecLoader.loadClass(HttpMethod.class.getName());
      Object httpRequest =
          codecLoader
              .loadClass(DefaultHttpRequest.class.getName())
              .getConstructor(versionType, methodType, String.class)
              .newInstance(
                  versionType.getField("HTTP_1_1").get(null),
                  methodType.getField("GET").get(null),
                  "/");
      Class<?> requestType = helperLoader.loadClass(NettyCommonRequest.class.getName());
      Object request =
          requestType
              .getMethod("create", codecLoader.loadClass(HttpRequest.class.getName()), channelType)
              .invoke(null, httpRequest, channel);
      Method getScheme =
          helperLoader
              .loadClass(HttpSchemeUtil.class.getName())
              .getMethod("getScheme", requestType);
      assertThat(getScheme.invoke(null, request)).isEqualTo("http");

      SSLEngine engine = SSLContext.getDefault().createSSLEngine();
      engine.setUseClientMode(false);
      Object sslHandler =
          codecLoader
              .loadClass(SslHandler.class.getName())
              .getConstructor(SSLEngine.class)
              .newInstance(engine);
      Object pipeline = channelType.getMethod("pipeline").invoke(channel);
      transportLoader
          .loadClass(ChannelPipeline.class.getName())
          .getMethod(
              "addLast", String.class, transportLoader.loadClass(ChannelHandler.class.getName()))
          .invoke(pipeline, "ssl", sslHandler);
      assertThat(getScheme.invoke(null, request)).isEqualTo("https");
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
    URL helpers = locationOf(helperClass);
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

  private static URL locationOf(Class<?> type) {
    return type.getProtectionDomain().getCodeSource().getLocation();
  }
}
