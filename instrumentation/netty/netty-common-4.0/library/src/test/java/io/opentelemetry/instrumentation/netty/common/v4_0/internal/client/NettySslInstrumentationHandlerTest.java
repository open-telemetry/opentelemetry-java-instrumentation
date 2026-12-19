/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.netty.common.v4_0.internal.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import org.junit.jupiter.api.Test;

class NettySslInstrumentationHandlerTest {

  private static final VirtualField<ChannelHandler, ChannelHandler> HANDLER =
      VirtualField.find(ChannelHandler.class, ChannelHandler.class);

  @Test
  void clearsLinkWhenConnectFailsWithoutHandshake() {
    ChannelHandler realHandler =
        new ChannelDuplexHandler() {
          @Override
          public void connect(
              ChannelHandlerContext ctx,
              SocketAddress remoteAddress,
              SocketAddress localAddress,
              ChannelPromise promise) {
            promise.setFailure(new ConnectException("connection failed"));
          }
        };
    NettySslInstrumentationHandler handler =
        new NettySslInstrumentationHandler(mock(NettySslInstrumenter.class), realHandler);
    EmbeddedChannel channel = new EmbeddedChannel();
    try {
      channel.pipeline().addLast(realHandler, handler);
      HANDLER.set(realHandler, handler);

      assertThat(
              channel
                  .connect(new InetSocketAddress("127.0.0.1", 8080))
                  .awaitUninterruptibly()
                  .cause())
          .isInstanceOf(ConnectException.class);

      assertThat(HANDLER.get(realHandler)).isNull();
    } finally {
      channel.close();
    }
  }

  @Test
  void clearsLinkWhenRemovedBeforeHandshake() {
    ChannelHandler realHandler = new ChannelDuplexHandler();
    NettySslInstrumentationHandler handler =
        new NettySslInstrumentationHandler(mock(NettySslInstrumenter.class), realHandler);
    EmbeddedChannel channel = new EmbeddedChannel();
    try {
      channel.pipeline().addLast(handler);
      HANDLER.set(realHandler, handler);

      channel.pipeline().remove(handler);

      assertThat(HANDLER.get(realHandler)).isNull();
    } finally {
      channel.close();
    }
  }

  @Test
  void clearsLinkWhenChannelClosesBeforeHandshake() {
    ChannelHandler realHandler = new ChannelDuplexHandler();
    NettySslInstrumentationHandler handler =
        new NettySslInstrumentationHandler(mock(NettySslInstrumenter.class), realHandler);
    EmbeddedChannel channel = new EmbeddedChannel();
    try {
      channel.pipeline().addLast(handler);
      HANDLER.set(realHandler, handler);

      channel.close();

      assertThat(HANDLER.get(realHandler)).isNull();
    } finally {
      channel.close();
    }
  }
}
