/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v3_8;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import org.jboss.netty.channel.Channel;
import org.jboss.netty.channel.ChannelPipeline;
import org.jboss.netty.handler.codec.http.DefaultHttpRequest;
import org.jboss.netty.handler.codec.http.HttpMethod;
import org.jboss.netty.handler.codec.http.HttpRequest;
import org.jboss.netty.handler.codec.http.HttpVersion;
import org.jboss.netty.handler.ssl.SslHandler;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class NettyRequestTest {

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void snapshotsNetworkAttributes(boolean tls) {
    Channel channel = mock(Channel.class);
    ChannelPipeline pipeline = mock(ChannelPipeline.class);
    when(channel.getPipeline()).thenReturn(pipeline);
    if (tls) {
      when(pipeline.get(SslHandler.class)).thenReturn(mock(SslHandler.class));
    }
    InetSocketAddress peer = new InetSocketAddress(InetAddress.getLoopbackAddress(), 8080);
    InetSocketAddress local = new InetSocketAddress(InetAddress.getLoopbackAddress(), 12345);
    when(channel.getRemoteAddress()).thenReturn(peer);
    when(channel.getLocalAddress()).thenReturn(local);
    HttpRequest httpRequest = new DefaultHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/");

    NettyRequest request = NettyRequest.create(httpRequest, channel);
    when(channel.getRemoteAddress()).thenReturn(null);
    when(channel.getLocalAddress()).thenReturn(null);

    assertThat(request.scheme()).isEqualTo(tls ? "https" : "http");
    assertThat(request.networkTransport()).isEqualTo("tcp");
    assertThat(request.remoteAddress()).isEqualTo(peer);
    assertThat(request.localAddress()).isEqualTo(local);
  }
}
