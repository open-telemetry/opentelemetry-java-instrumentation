/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v4_0;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerAdapter;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.http.HttpClientCodec;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ChannelPipelineTest {

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  private static final Class<?> defaultChannelPipelineClass = getDefaultChannelPipelineClass();

  private static Class<?> getDefaultChannelPipelineClass() {
    try {
      return Class.forName("io.netty.channel.DefaultChannelPipeline");
    } catch (ClassNotFoundException ignored) {
      return null;
    }
  }

  @NotNull
  private static Constructor<?> getConstructor() throws NoSuchMethodException {
    assertThat(defaultChannelPipelineClass).isNotNull();
    Constructor<?> constructor = defaultChannelPipelineClass.getDeclaredConstructor(Channel.class);
    constructor.setAccessible(true);
    return constructor;
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void shouldNotAddTracingHandlerWhenPipelineUpdateFails(boolean replace)
      throws ReflectiveOperationException {
    EmbeddedChannel channel = new EmbeddedChannel(new NoopChannelHandler());
    ChannelPipeline pipeline = (ChannelPipeline) getConstructor().newInstance(channel);
    pipeline.addLast("http", new NoopChannelHandler());
    pipeline.addLast("other", new NoopChannelHandler());
    List<String> originalNames = new ArrayList<>(pipeline.names());
    HttpClientCodec handler = new HttpClientCodec();

    assertThatThrownBy(
            () -> {
              if (replace) {
                pipeline.replace("other", "http", handler);
              } else {
                pipeline.addLast("http", handler);
              }
            })
        .isInstanceOf(IllegalArgumentException.class);

    assertThat(pipeline.names()).containsExactlyElementsOf(originalNames);

    HttpClientCodec nextHandler = new HttpClientCodec();
    pipeline.addLast("codec", nextHandler);
    assertThat(pipeline.get("codec")).isSameAs(nextHandler);
    assertThat(pipeline.last().getClass().getSimpleName()).isEqualTo("HttpClientTracingHandler");
  }

  // regression test for
  // https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/1373
  // and https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/4040
  @ParameterizedTest
  @CsvSource({"by instance", "by class", "by name", "first"})
  void testRemoveOurHandler(String testName) throws ReflectiveOperationException {
    EmbeddedChannel channel = new EmbeddedChannel(new NoopChannelHandler());
    ChannelPipeline channelPipeline = (ChannelPipeline) getConstructor().newInstance(channel);
    HttpClientCodec handler = new HttpClientCodec();

    // no handlers initially except the default one
    assertThatPipelineHasNoUserHandlers(channelPipeline);

    // add handler
    channelPipeline.addLast("http", handler);
    assertThat(channelPipeline.first()).isEqualTo(handler);
    // our handler was also added
    assertThat(channelPipeline.last().getClass().getSimpleName())
        .isEqualTo("HttpClientTracingHandler");
    assertThat(channelPipeline.toMap()).hasSize(1);

    if ("by instance".equals(testName)) {
      channelPipeline.remove(handler);
    } else if ("by class".equals(testName)) {
      channelPipeline.remove(handler.getClass());
    } else if ("by name".equals(testName)) {
      channelPipeline.remove("http");
    } else if ("first".equals(testName)) {
      channelPipeline.removeFirst();
    }

    // removing handler also removes our handler
    assertThatPipelineHasNoUserHandlers(channelPipeline);
  }

  // regression test for
  // https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/4040
  @ParameterizedTest
  @CsvSource({"by instance", "by class", "by name"})
  void shouldReplaceHandler(String desc) throws ReflectiveOperationException {
    EmbeddedChannel channel = new EmbeddedChannel(new NoopChannelHandler());
    ChannelPipeline channelPipeline = (ChannelPipeline) getConstructor().newInstance(channel);
    HttpClientCodec httpHandler = new HttpClientCodec();

    // no handlers initially except the default one
    assertThatPipelineHasNoUserHandlers(channelPipeline);

    NoopChannelHandler noopHandler = new NoopChannelHandler();
    channelPipeline.addFirst("test", noopHandler);

    // only the noop handler
    assertThat(channelPipeline.first()).isEqualTo(noopHandler);
    assertThat(channelPipeline.toMap()).hasSize(1);

    if ("by instance".equals(desc)) {
      channelPipeline.replace(noopHandler, "http", httpHandler);
    } else if ("by class".equals(desc)) {
      channelPipeline.replace(noopHandler.getClass(), "http", httpHandler);
    } else if ("by name".equals(desc)) {
      channelPipeline.replace("test", "http", httpHandler);
    }

    // noop handler was removed; http and instrumentation handlers were added
    assertThat(channelPipeline.first()).isEqualTo(httpHandler);
    assertThat(channelPipeline.last().getClass().getSimpleName())
        .isEqualTo("HttpClientTracingHandler");
    assertThat(channelPipeline.toMap()).hasSize(1);

    NoopChannelHandler anotherNoopHandler = new NoopChannelHandler();
    channelPipeline.replace("http", "test", anotherNoopHandler);

    // http and instrumentation handlers were removed; noop handler was added
    assertThat(channelPipeline.first()).isEqualTo(anotherNoopHandler);
  }

  // regression test for
  // https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/4056
  @Test
  void shouldAddAfterAndRemoveLastHandler() throws ReflectiveOperationException {
    EmbeddedChannel channel = new EmbeddedChannel(new NoopChannelHandler());
    ChannelPipeline channelPipeline = (ChannelPipeline) getConstructor().newInstance(channel);
    HttpClientCodec httpHandler = new HttpClientCodec();

    // no handlers initially
    assertThatPipelineHasNoUserHandlers(channelPipeline);

    // Add http and instrumentation handlers
    channelPipeline.addLast("http", httpHandler);
    assertThat(httpHandler).isEqualTo(channelPipeline.first());
    assertThat(channelPipeline.last().getClass().getSimpleName())
        .isEqualTo("HttpClientTracingHandler");
    assertThat(channelPipeline.toMap()).hasSize(1);

    NoopChannelHandler noopHandler = new NoopChannelHandler();
    channelPipeline.addAfter("http", "noop", noopHandler);

    // instrumentation handler is between http and noop handlers
    assertThat(httpHandler).isEqualTo(channelPipeline.first());
    assertThat(noopHandler).isEqualTo(channelPipeline.last());
    assertThat(channelPipeline.toMap()).hasSize(2);

    // http and instrumentation handlers will remain when last handler is removed
    {
      ChannelHandler removed = channelPipeline.removeLast();
      assertThat(removed).isEqualTo(noopHandler);
      assertThat(httpHandler).isEqualTo(channelPipeline.first());
      assertThat(channelPipeline.last().getClass().getSimpleName())
          .isEqualTo("HttpClientTracingHandler");
      assertThat(channelPipeline.toMap()).hasSize(1);
    }

    // there is no handler in pipeline when last handler is removed
    {
      ChannelHandler removed = channelPipeline.removeLast();
      assertThat(removed).isEqualTo(httpHandler);
      assertThatPipelineHasNoUserHandlers(channelPipeline);
    }
  }

  // regression test for
  // https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/10377
  @Test
  void ourHandlerNotInHandlerMap() throws ReflectiveOperationException {
    EmbeddedChannel channel = new EmbeddedChannel(new NoopChannelHandler());
    ChannelPipeline channelPipeline = (ChannelPipeline) getConstructor().newInstance(channel);
    HttpClientCodec httpHandler = new HttpClientCodec();

    // no handlers initially
    assertThatPipelineHasNoUserHandlers(channelPipeline);

    // add handler
    channelPipeline.addLast("http", httpHandler);
    assertThat(channelPipeline.first()).isEqualTo(httpHandler);

    // our handler was also added
    assertThat(channelPipeline.last().getClass().getSimpleName())
        .isEqualTo("HttpClientTracingHandler");

    // our handler is not in handlers map
    assertThat(channelPipeline.toMap()).hasSize(1);

    // our handler is not in handlers iterator
    List<ChannelHandler> list = new ArrayList<>();
    channelPipeline
        .iterator()
        .forEachRemaining(entry -> {
          list.add(entry.getValue());
        });
    assertThat(list).containsExactly(httpHandler);
  }

  private static void assertThatPipelineHasNoUserHandlers(ChannelPipeline channelPipeline) {
    ChannelHandler first = channelPipeline.first();
    // In early Netty 4.0.x there was a bug that caused first() to return the internal
    // TailHandler sentinel on an empty pipeline; from 4.0.20.Final onward (and in all 4.1.x)
    // it returns null.
    if (first != null) {
      assertThat(first.getClass().getName())
          .isEqualTo("io.netty.channel.DefaultChannelPipeline$TailHandler");
    }
    assertThat(channelPipeline.last()).isNull();
    assertThat(channelPipeline.toMap()).isEmpty();
  }

  private static class NoopChannelHandler extends ChannelHandlerAdapter {}
}
