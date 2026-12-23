/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v3_8;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static org.assertj.core.api.Assertions.catchThrowable;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.nio.channels.ClosedChannelException;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicReference;
import org.jboss.netty.buffer.ChannelBuffer;
import org.jboss.netty.buffer.ChannelBuffers;
import org.jboss.netty.channel.Channel;
import org.jboss.netty.channel.ChannelFuture;
import org.jboss.netty.channel.ChannelFutureListener;
import org.jboss.netty.channel.ChannelHandlerContext;
import org.jboss.netty.channel.ChannelPipeline;
import org.jboss.netty.channel.ChannelStateEvent;
import org.jboss.netty.channel.Channels;
import org.jboss.netty.channel.MessageEvent;
import org.jboss.netty.channel.SimpleChannelDownstreamHandler;
import org.jboss.netty.channel.SimpleChannelUpstreamHandler;
import org.jboss.netty.channel.local.DefaultLocalClientChannelFactory;
import org.jboss.netty.handler.codec.PrematureChannelClosureException;
import org.jboss.netty.handler.codec.embedder.CodecEmbedderException;
import org.jboss.netty.handler.codec.embedder.DecoderEmbedder;
import org.jboss.netty.handler.codec.embedder.EncoderEmbedder;
import org.jboss.netty.handler.codec.http.DefaultHttpRequest;
import org.jboss.netty.handler.codec.http.HttpClientCodec;
import org.jboss.netty.handler.codec.http.HttpMethod;
import org.jboss.netty.handler.codec.http.HttpRequest;
import org.jboss.netty.handler.codec.http.HttpRequestEncoder;
import org.jboss.netty.handler.codec.http.HttpResponse;
import org.jboss.netty.handler.codec.http.HttpResponseDecoder;
import org.jboss.netty.handler.codec.http.HttpServerCodec;
import org.jboss.netty.handler.codec.http.HttpVersion;
import org.jboss.netty.util.CharsetUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class Netty38ChannelLifecycleTest {

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void endsClientRequestWhenChannelClosesWithoutResponse(boolean failOnMissingResponse) {
    EncoderEmbedder<ChannelBuffer> channel =
        new EncoderEmbedder<>(new HttpClientCodec(4096, 8192, 8192, failOnMissingResponse));
    channel
        .getPipeline()
        .addBefore(
            "SINK",
            "application",
            new SimpleChannelUpstreamHandler() {
              @Override
              public void channelClosed(ChannelHandlerContext ctx, ChannelStateEvent event)
                  throws Exception {
                testing.runWithSpan("close callback", () -> {});
                super.channelClosed(ctx, event);
              }
            });
    Throwable closeFailure;
    try {
      testing.runWithSpan("caller", () -> channel.offer(newClientRequest()));
      assertThat(testing.spans()).extracting(SpanData::getName).containsExactly("caller");
    } finally {
      closeFailure = catchThrowable(channel::finish);
    }

    Throwable expected;
    if (failOnMissingResponse) {
      assertThat(closeFailure)
          .isInstanceOf(CodecEmbedderException.class)
          .hasCauseInstanceOf(PrematureChannelClosureException.class);
      expected = closeFailure.getCause();
    } else {
      assertThat(closeFailure).isNull();
      expected = new ClosedChannelException();
    }

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("caller").hasNoParent(),
            span ->
                span.hasName("GET")
                    .hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasStatus(StatusData.error())
                    .hasException(expected),
            span -> span.hasName("close callback").hasParent(trace.getSpan(0))));
  }

  @Test
  void endsClientRequestWhenWriteFutureFails() {
    EncoderEmbedder<ChannelBuffer> channel = new EncoderEmbedder<>(new HttpClientCodec());
    channel
        .getPipeline()
        .addFirst(
            "deferWrite",
            new SimpleChannelDownstreamHandler() {
              @Override
              public void writeRequested(ChannelHandlerContext ctx, MessageEvent event) {
                // Complete the future from the test, without sending an exception event.
              }
            });
    IllegalStateException failure = new IllegalStateException("write failed");
    try {
      ChannelFuture write = channel.getPipeline().getChannel().write(newClientRequest());
      assertThat(testing.spans()).isEmpty();
      assertThat(write.setFailure(failure)).isTrue();
      assertThat(testing.spans()).hasSize(1);
    } finally {
      channel.finish();
    }

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("GET")
                .hasKind(SpanKind.CLIENT)
                .hasNoParent()
                .hasStatus(StatusData.error())
                .hasException(failure)));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void recordsWriteFailureWhenEarlierListenerClosesChannel(boolean combinedCodec) {
    ChannelPipeline pipeline = deferredClientPipeline(combinedCodec);
    pipeline.addLast(
        "closeOnFailure",
        new SimpleChannelDownstreamHandler() {
          @Override
          public void writeRequested(ChannelHandlerContext ctx, MessageEvent event)
              throws Exception {
            event.getFuture().addListener(ChannelFutureListener.CLOSE_ON_FAILURE);
            super.writeRequested(ctx, event);
          }
        });
    pipeline.addLast("application", closeCallbackHandler(() -> {}));

    Channel channel = new DefaultLocalClientChannelFactory().newChannel(pipeline);
    IllegalStateException failure = new IllegalStateException("write failed");
    try {
      ChannelFuture write = testing.runWithSpan("caller", () -> channel.write(newClientRequest()));
      assertThat(write.isDone()).isFalse();
      assertThat(write.setFailure(failure)).isTrue();
      assertThat(channel.isOpen()).isFalse();
    } finally {
      channel.close().awaitUninterruptibly();
    }

    assertWriteFailureAndClose(failure);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void runsCloseCallbackInCallerContextWhenLaterListenerClosesChannel(boolean combinedCodec) {
    ContextKey<String> key = ContextKey.named("write-caller");
    AtomicReference<String> closeValue = new AtomicReference<>();
    ChannelPipeline pipeline = deferredClientPipeline(combinedCodec);
    pipeline.addLast(
        "application", closeCallbackHandler(() -> closeValue.set(Context.current().get(key))));

    Channel channel = new DefaultLocalClientChannelFactory().newChannel(pipeline);
    IllegalStateException failure = new IllegalStateException("write failed");
    try {
      ChannelFuture write =
          testing.runWithSpan(
              "caller",
              () -> {
                try (Scope ignored = Context.current().with(key, "caller").makeCurrent()) {
                  return channel.write(newClientRequest());
                }
              });
      write.addListener(ChannelFutureListener.CLOSE_ON_FAILURE);
      assertThat(write.isDone()).isFalse();
      try (Scope ignored = Context.current().with(key, "completer").makeCurrent()) {
        assertThat(write.setFailure(failure)).isTrue();
        assertThat(Context.current().get(key)).isEqualTo("completer");
      }
      assertThat(channel.isOpen()).isFalse();
    } finally {
      channel.close().awaitUninterruptibly();
    }

    assertThat(closeValue).hasValue("caller");
    assertWriteFailureAndClose(failure);
  }

  @Test
  void recordsCancellationWhenEarlierListenerClosesChannel() {
    ChannelPipeline pipeline = deferredClientPipeline(true);
    pipeline.addLast("application", closeCallbackHandler(() -> {}));

    Channel channel = new DefaultLocalClientChannelFactory().newChannel(pipeline);
    try {
      ChannelFuture write = Channels.future(channel, true);
      write.addListener(ChannelFutureListener.CLOSE_ON_FAILURE);
      testing.runWithSpan(
          "caller",
          () -> Channels.write(pipeline.getContext("application"), write, newClientRequest()));
      assertThat(write.cancel()).isTrue();
      assertThat(channel.isOpen()).isFalse();
    } finally {
      channel.close().awaitUninterruptibly();
    }

    assertWriteFailureAndClose(new CancellationException());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void endsFailedWriteWhenListenerRetriesOnSameChannel(boolean earlierListener) {
    ChannelPipeline pipeline = deferredClientPipeline(false);
    pipeline.addLast("application", closeCallbackHandler(() -> {}));
    Channel channel = new DefaultLocalClientChannelFactory().newChannel(pipeline);
    IllegalStateException failure = new IllegalStateException("write failed");
    AtomicReference<ChannelFuture> retry = new AtomicReference<>();
    ChannelFutureListener retryOnFailure =
        future -> {
          if (!future.isSuccess()) {
            retry.set(testing.runWithSpan("retry caller", () -> channel.write(newClientRequest())));
          }
        };
    try {
      ChannelFuture write = Channels.future(channel);
      if (earlierListener) {
        write.addListener(retryOnFailure);
      }
      testing.runWithSpan(
          "caller",
          () -> Channels.write(pipeline.getContext("application"), write, newClientRequest()));
      if (!earlierListener) {
        write.addListener(retryOnFailure);
      }
      assertThat(write.setFailure(failure)).isTrue();
      ChannelFuture retryWrite = retry.get();
      assertThat(retryWrite).isNotNull();
      assertThat(retryWrite.setSuccess()).isTrue();
      Channels.fireMessageReceived(
          channel,
          ChannelBuffers.copiedBuffer(
              "HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n", CharsetUtil.US_ASCII));
    } finally {
      channel.close().awaitUninterruptibly();
    }

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("caller").hasNoParent(),
                span ->
                    span.hasName("GET")
                        .hasKind(SpanKind.CLIENT)
                        .hasParent(trace.getSpan(0))
                        .hasStatus(StatusData.error())
                        .hasException(failure)),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("retry caller").hasNoParent(),
                span ->
                    span.hasName("GET")
                        .hasKind(SpanKind.CLIENT)
                        .hasParent(trace.getSpan(0))
                        .hasStatus(StatusData.unset())
                        .hasAttribute(HTTP_RESPONSE_STATUS_CODE, 200L)),
        trace ->
            trace.hasSpansSatisfyingExactly(span -> span.hasName("close callback").hasNoParent()));
  }

  @Test
  void runsResponseCallbackInCallerContext() {
    EncoderEmbedder<ChannelBuffer> embedder = new EncoderEmbedder<>(new HttpClientCodec());
    embedder
        .getPipeline()
        .addBefore(
            "SINK",
            "application",
            new SimpleChannelUpstreamHandler() {
              @Override
              public void messageReceived(ChannelHandlerContext ctx, MessageEvent event)
                  throws Exception {
                if (event.getMessage() instanceof HttpResponse) {
                  testing.runWithSpan("response callback", () -> {});
                }
                super.messageReceived(ctx, event);
              }
            });
    try {
      testing.runWithSpan("caller", () -> embedder.offer(newClientRequest()));
      Channels.fireMessageReceived(
          embedder.getPipeline().getChannel(),
          ChannelBuffers.copiedBuffer(
              "HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n", CharsetUtil.US_ASCII));
    } finally {
      embedder.finish();
    }

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("caller").hasNoParent(),
            span ->
                span.hasName("GET")
                    .hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasStatus(StatusData.unset())
                    .hasAttribute(HTTP_RESPONSE_STATUS_CODE, 200L),
            span -> span.hasName("response callback").hasParent(trace.getSpan(0))));
  }

  @Test
  void endsServerRequestWhenChannelClosesWithoutResponse() {
    DecoderEmbedder<HttpRequest> channel = new DecoderEmbedder<>(new HttpServerCodec());
    try {
      channel.offer(
          ChannelBuffers.copiedBuffer(
              "GET / HTTP/1.1\r\nHost: localhost\r\n\r\n", CharsetUtil.US_ASCII));
      assertThat(testing.spans()).isEmpty();
    } finally {
      channel.finish();
    }

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("GET").hasKind(SpanKind.SERVER).hasNoParent()));
  }

  private static ChannelPipeline deferredClientPipeline(boolean combinedCodec) {
    ChannelPipeline pipeline = Channels.pipeline();
    pipeline.addLast(
        "deferWrite",
        new SimpleChannelDownstreamHandler() {
          @Override
          public void writeRequested(ChannelHandlerContext ctx, MessageEvent event) {
            // The test completes the encoded write's future.
          }
        });
    if (combinedCodec) {
      pipeline.addLast("codec", new HttpClientCodec(4096, 8192, 8192, true));
    } else {
      pipeline.addLast("decoder", new HttpResponseDecoder());
      pipeline.addLast("encoder", new HttpRequestEncoder());
    }
    return pipeline;
  }

  private static SimpleChannelUpstreamHandler closeCallbackHandler(Runnable callback) {
    return new SimpleChannelUpstreamHandler() {
      @Override
      public void channelClosed(ChannelHandlerContext ctx, ChannelStateEvent event)
          throws Exception {
        testing.runWithSpan("close callback", callback::run);
        super.channelClosed(ctx, event);
      }
    };
  }

  private static void assertWriteFailureAndClose(Throwable failure) {
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("caller").hasNoParent(),
            span ->
                span.hasName("GET")
                    .hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasStatus(StatusData.error())
                    .hasAttribute(ERROR_TYPE, failure.getClass().getName())
                    .hasException(failure),
            span -> span.hasName("close callback").hasParent(trace.getSpan(0))));
  }

  private static HttpRequest newClientRequest() {
    HttpRequest request = new DefaultHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.GET, "/");
    request.headers().set("Host", "localhost");
    return request;
  }
}
