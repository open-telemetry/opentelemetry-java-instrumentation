/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.netty.common.v4_0.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.ChannelPromise;
import io.netty.channel.DefaultChannelPromise;
import io.netty.channel.local.LocalAddress;
import io.netty.channel.local.LocalChannel;
import io.netty.handler.codec.ByteToMessageDecoder;
import io.netty.handler.codec.http.DefaultHttpRequest;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.handler.ssl.SslHandler;
import io.netty.handler.ssl.SslHandshakeCompletionEvent;
import io.netty.util.Signal;
import io.netty.util.concurrent.ImmediateEventExecutor;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.netty.common.v4_0.internal.client.NettySslInstrumentationHandler;
import io.opentelemetry.instrumentation.netty.common.v4_0.internal.client.NettySslInstrumenter;
import io.opentelemetry.instrumentation.netty.common.v4_0.internal.client.NettySslRequest;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.security.NoSuchAlgorithmException;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLHandshakeException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

class SslClassLoaderTest {

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void detectsHttpsWhenSslIsVisibleToOnlyOneLoader(boolean sslInCodecLoader)
      throws ReflectiveOperationException, IOException, NoSuchAlgorithmException {
    String helperPackage = HttpSchemeUtil.class.getPackage().getName() + ".";
    ClassLoader sharedDependencies =
        new ClassLoader(getClass().getClassLoader()) {
          @Override
          protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (name.startsWith("io.netty.") || name.startsWith(helperPackage)) {
              throw new ClassNotFoundException(name);
            }
            return super.loadClass(name, resolve);
          }
        };
    URL httpJar = locationOf(HttpRequest.class);
    URL codecJar = locationOf(ByteToMessageDecoder.class);
    URL sslJar = locationOf(SslHandler.class);
    URL helperClasses = locationOf(HttpSchemeUtil.class);
    try (URLClassLoader transportLoader =
            new URLClassLoader(
                new URL[] {
                  locationOf(Channel.class), locationOf(ByteBuf.class), locationOf(Signal.class)
                },
                sharedDependencies);
        URLClassLoader codecLoader =
            new URLClassLoader(
                sslInCodecLoader
                    ? new URL[] {httpJar, codecJar, sslJar}
                    : new URL[] {httpJar, codecJar},
                transportLoader);
        URLClassLoader helperLoader =
            new URLClassLoader(
                sslInCodecLoader ? new URL[] {helperClasses} : new URL[] {helperClasses, sslJar},
                transportLoader) {
              @Override
              protected Class<?> loadClass(String name, boolean resolve)
                  throws ClassNotFoundException {
                if (name.startsWith("io.netty.handler.codec.")) {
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
      ClassLoader sslLoader = sslInCodecLoader ? codecLoader : helperLoader;
      Object sslHandler =
          sslLoader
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
  void reportsHandshakeFailureThroughSslHandlerLoader() throws Exception {
    Channel channel = new LocalChannel();
    ChannelHandlerContext ctx = mock(ChannelHandlerContext.class);
    when(ctx.channel()).thenReturn(channel);
    when(ctx.pipeline()).thenReturn(channel.pipeline());
    NettySslInstrumenter instrumenter = mock(NettySslInstrumenter.class);
    Context handshakeContext = mock(Context.class);
    when(instrumenter.shouldStart(any(Context.class), any(NettySslRequest.class))).thenReturn(true);
    when(instrumenter.start(any(Context.class), any(NettySslRequest.class)))
        .thenReturn(handshakeContext);

    ClassLoader sharedDependencies =
        new ClassLoader(getClass().getClassLoader()) {
          @Override
          protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (name.startsWith("io.netty.handler.ssl.")) {
              throw new ClassNotFoundException(name);
            }
            return super.loadClass(name, resolve);
          }
        };
    try (URLClassLoader sslLoader =
        new URLClassLoader(new URL[] {locationOf(SslHandler.class)}, sharedDependencies)) {
      SSLEngine engine = SSLContext.getDefault().createSSLEngine();
      engine.setUseClientMode(true);
      ChannelHandler sslHandler =
          sslLoader
              .loadClass(SslHandler.class.getName())
              .asSubclass(ChannelHandler.class)
              .getConstructor(SSLEngine.class)
              .newInstance(engine);
      NettySslInstrumentationHandler handler =
          new NettySslInstrumentationHandler(instrumenter, sslHandler);
      handler.channelRegistered(ctx);
      ChannelPromise promise = new DefaultChannelPromise(channel, ImmediateEventExecutor.INSTANCE);
      handler.connect(ctx, new LocalAddress("server"), null, promise);
      promise.setSuccess();

      SSLHandshakeException failure = new SSLHandshakeException("handshake failed");
      Object event =
          sslLoader
              .loadClass(SslHandshakeCompletionEvent.class.getName())
              .getConstructor(Throwable.class)
              .newInstance(failure);
      assertThat(event).isNotInstanceOf(SslHandshakeCompletionEvent.class);
      handler.userEventTriggered(ctx, event);

      ArgumentCaptor<NettySslRequest> request = ArgumentCaptor.forClass(NettySslRequest.class);
      verify(instrumenter).start(same(Context.current()), request.capture());
      verify(instrumenter).end(same(handshakeContext), same(request.getValue()), same(failure));
    }
  }

  private static URL locationOf(Class<?> type) {
    return type.getProtectionDomain().getCodeSource().getLocation();
  }
}
