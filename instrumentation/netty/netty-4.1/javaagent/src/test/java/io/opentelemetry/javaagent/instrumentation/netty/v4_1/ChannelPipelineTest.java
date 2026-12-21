/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v4_1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerAdapter;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.ChannelPromise;
import io.netty.channel.DefaultChannelPipeline;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.http.HttpClientCodec;
import io.netty.handler.ssl.SslHandler;
import io.netty.handler.ssl.SslHandshakeCompletionEvent;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.stream.Stream;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class ChannelPipelineTest {

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  private EmbeddedChannel channel;
  private ChannelPipeline channelPipeline;
  private ChannelHandler handler;

  static Stream<Arguments> removeMethodProvider() {
    return Stream.of(
        argumentSet(
            "by instance",
            (BiConsumer<ChannelPipeline, ChannelHandler>)
                (pipeline, handler) -> pipeline.remove(handler)),
        argumentSet(
            "by class",
            (BiConsumer<ChannelPipeline, ChannelHandler>)
                (pipeline, handler) -> pipeline.remove(handler.getClass())),
        argumentSet(
            "by name",
            (BiConsumer<ChannelPipeline, ChannelHandler>)
                (pipeline, handler) -> pipeline.remove("http")),
        argumentSet(
            "first",
            (BiConsumer<ChannelPipeline, ChannelHandler>)
                (pipeline, handler) -> pipeline.removeFirst()));
  }

  @BeforeEach
  void setUp() {
    channel = new EmbeddedChannel();
    channelPipeline = new DefaultChannelPipeline(channel) {};
    handler = new HttpClientCodec();
  }

  @Test
  void addAfterKeepsSslTracingHandlerAdjacentAfterFailedConnect() throws NoSuchAlgorithmException {
    ConnectException failure = new ConnectException("connect rejected");
    ChannelOutboundHandlerAdapter rejectConnect =
        new ChannelOutboundHandlerAdapter() {
          @Override
          public void connect(
              ChannelHandlerContext ctx,
              SocketAddress remoteAddress,
              SocketAddress localAddress,
              ChannelPromise promise) {
            promise.setFailure(failure);
          }
        };
    EmbeddedChannel sslChannel = new EmbeddedChannel(rejectConnect);
    try {
      ChannelPipeline pipeline = sslChannel.pipeline();
      pipeline.addLast("ssl", serverSslHandler());
      ChannelHandler tracingHandler = pipeline.last();
      assertThat(tracingHandler.getClass().getSimpleName())
          .isEqualTo("NettySslInstrumentationHandler");
      assertThat(sslChannel.connect(new InetSocketAddress(0)).cause()).isSameAs(failure);
      assertThat(sslChannel.isOpen()).isTrue();

      ChannelHandler next = new NoopChannelHandler();
      pipeline.addAfter("ssl", "next", next);

      assertThat(pipeline.context(tracingHandler)).isNotNull();
      assertThat(pipeline.last()).isSameAs(next);
    } finally {
      sslChannel.finish();
    }
  }

  @Test
  void addsAfterSslHandlerWhenTracingHandlerHasRemovedItself() throws NoSuchAlgorithmException {
    EmbeddedChannel sslChannel = new EmbeddedChannel();
    try {
      ChannelPipeline pipeline = sslChannel.pipeline();
      pipeline.addLast("ssl", serverSslHandler());
      ChannelHandler tracingHandler = pipeline.last();
      assertThat(tracingHandler.getClass().getSimpleName())
          .isEqualTo("NettySslInstrumentationHandler");

      pipeline.fireUserEventTriggered(SslHandshakeCompletionEvent.SUCCESS);
      assertThat(pipeline.context(tracingHandler)).isNull();

      ChannelHandler next = new NoopChannelHandler();
      pipeline.addAfter("ssl", "next", next);
      assertThat(pipeline.last()).isSameAs(next);
    } finally {
      sslChannel.finish();
    }
  }

  private static SslHandler serverSslHandler() throws NoSuchAlgorithmException {
    SSLEngine engine = SSLContext.getDefault().createSSLEngine();
    engine.setUseClientMode(false);
    return new SslHandler(engine);
  }

  @Test
  void leavesTracingHandlerWithNewOwnerWhenItsNameIsReused() {
    channelPipeline.addLast("http", handler);
    ChannelHandler originalTracingHandler = channelPipeline.last();
    String tracingName = channelPipeline.context(originalTracingHandler).name();
    channelPipeline.remove(originalTracingHandler);

    channelPipeline.addLast("other", new HttpClientCodec());
    ChannelHandler replacementTracingHandler = channelPipeline.get(tracingName);
    assertThat(replacementTracingHandler).isNotNull().isNotSameAs(originalTracingHandler);

    channelPipeline.addAfter("http", "next", new NoopChannelHandler());
    assertThat(channelPipeline.names()).containsSequence("http", "next", "other", tracingName);

    channelPipeline.remove(handler);
    assertThat(channelPipeline.get(tracingName)).isSameAs(replacementTracingHandler);
  }

  // regression test for
  // https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/1373
  // and https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/4040
  @ParameterizedTest
  @MethodSource("removeMethodProvider")
  @DisplayName("Test remove our handler")
  void testRemoveOurHandler(BiConsumer<ChannelPipeline, ChannelHandler> removeMethod) {
    // when no handlers
    assertThat(channelPipeline.first()).isNull();
    assertThat(channelPipeline.last()).isNull();
    assertThat(channelPipeline.toMap()).isEmpty();

    // then add handler
    channelPipeline.addLast("http", handler);
    assertThat(channelPipeline.first()).isEqualTo(handler);
    assertThat(channelPipeline.toMap()).hasSize(1);

    // our handler was also added
    assertThat(channelPipeline.last().getClass().getSimpleName())
        .isEqualTo("HttpClientTracingHandler");

    // and
    removeMethod.accept(channelPipeline, handler);
    // removing handler also removes our handler
    assertThat(channelPipeline.first()).isNull();
    assertThat(channelPipeline.last()).isNull();
    assertThat(channelPipeline.toMap()).isEmpty();
  }

  static Stream<Arguments> replaceMethodProvider() {
    return Stream.of(
        argumentSet(
            "by instance",
            (ReplaceMethod)
                (pipeline, oldName, oldHandler, newName, newHandler) ->
                    pipeline.replace(oldHandler, newName, newHandler)),
        argumentSet(
            "by class",
            (ReplaceMethod)
                (pipeline, oldName, oldHandler, newName, newHandler) ->
                    pipeline.replace(oldHandler.getClass(), newName, newHandler)),
        argumentSet(
            "by name",
            (ReplaceMethod)
                (pipeline, oldName, oldHandler, newName, newHandler) ->
                    pipeline.replace(oldName, newName, newHandler)));
  }

  @FunctionalInterface
  interface ReplaceMethod {
    void accept(
        ChannelPipeline pipeline,
        String oldName,
        ChannelHandler oldHandler,
        String newName,
        ChannelHandler newHandler);
  }

  // regression test for
  //   https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/4040
  @ParameterizedTest
  @MethodSource("replaceMethodProvider")
  @DisplayName("Test replace our handler")
  void testReplaceOurHandler(ReplaceMethod replaceMethod) {
    // no handlers initially
    assertThat(channelPipeline.first()).isNull();
    assertThat(channelPipeline.last()).isNull();
    assertThat(channelPipeline.toMap()).isEmpty();

    NoopChannelHandler noopHandler = new NoopChannelHandler();
    channelPipeline.addFirst("test", noopHandler);

    // only the noop handler
    assertThat(channelPipeline.first()).isEqualTo(noopHandler);
    assertThat(channelPipeline.toMap()).hasSize(1);

    // when
    replaceMethod.accept(channelPipeline, "test", noopHandler, "http", handler);

    // noop handler was removed; http and instrumentation handlers were added
    assertThat(channelPipeline.toMap()).hasSize(1);
    assertThat(channelPipeline.first()).isEqualTo(handler);
    assertThat(channelPipeline.last().getClass().getSimpleName())
        .isEqualTo("HttpClientTracingHandler");

    // replace again
    ChannelHandler anotherNoopHandler = new NoopChannelHandler();
    replaceMethod.accept(channelPipeline, "http", handler, "test", anotherNoopHandler);
    // http and instrumentation handlers were removed; noop handler was added
    assertThat(channelPipeline.first()).isEqualTo(anotherNoopHandler);
    assertThat(channelPipeline.toMap()).hasSize(1);
  }

  // regression test for
  // https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/4056
  @DisplayName("Should addAfter and removeLast handler")
  @Test
  void testAddAfterAndRemoveLast() {
    // no handlers initially
    assertThat(channelPipeline.first()).isNull();
    assertThat(channelPipeline.last()).isNull();
    assertThat(channelPipeline.toMap()).isEmpty();

    channelPipeline.addLast("http", handler);
    assertThat(channelPipeline.toMap()).hasSize(1);
    assertThat(channelPipeline.first()).isEqualTo(handler);
    assertThat(channelPipeline.last().getClass().getSimpleName())
        .isEqualTo("HttpClientTracingHandler");

    ChannelHandler noopHandler = new NoopChannelHandler();
    channelPipeline.addAfter("http", "noop", noopHandler);
    // instrumentation handler is between with http and noop;
    assertThat(channelPipeline.toMap()).hasSize(2);
    assertThat(channelPipeline.first()).isEqualTo(handler);
    assertThat(channelPipeline.last()).isEqualTo(noopHandler);

    assertThat(channelPipeline.removeLast()).isSameAs(noopHandler);
    // http and instrumentation handlers will be remained;
    assertThat(channelPipeline.toMap()).hasSize(1);
    assertThat(channelPipeline.first()).isEqualTo(handler);
    assertThat(channelPipeline.last().getClass().getSimpleName())
        .isEqualTo("HttpClientTracingHandler");

    ChannelHandler removed = channelPipeline.removeLast();
    // removing tracing handler also removes the http handler and returns it
    assertThat(channelPipeline.toMap()).isEmpty();
    assertThat(channelPipeline.first()).isNull();
    assertThat(channelPipeline.last()).isNull();
    assertThat(removed).isEqualTo(handler);
  }

  // regression test for
  // https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/10377
  @DisplayName("our handler not in handlers map")
  @Test
  void testHandlerNotInHandlersMap() {
    // no handlers initially
    assertThat(channelPipeline.first()).isNull();
    assertThat(channelPipeline.last()).isNull();
    assertThat(channelPipeline.toMap()).isEmpty();

    // add handler
    channelPipeline.addLast("http", handler);
    assertThat(channelPipeline.first()).isEqualTo(handler);
    assertThat(channelPipeline.last().getClass().getSimpleName())
        .isEqualTo("HttpClientTracingHandler");
    // our handler is not in handlers map
    assertThat(channelPipeline.toMap()).hasSize(1);
    // our handler is not in handlers iterator
    List<Map.Entry<String, ChannelHandler>> list = new ArrayList<>();
    channelPipeline.iterator().forEachRemaining(list::add);
    assertThat(list).hasSize(1);
  }

  private static class NoopChannelHandler extends ChannelHandlerAdapter {}
}
