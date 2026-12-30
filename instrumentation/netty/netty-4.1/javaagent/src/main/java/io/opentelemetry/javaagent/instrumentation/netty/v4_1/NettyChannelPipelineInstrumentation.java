/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v4_1;

import static io.opentelemetry.javaagent.instrumentation.netty.common.v4_0.VirtualFieldHelper.CHANNEL_HANDLER;
import static io.opentelemetry.javaagent.instrumentation.netty.v4_1.NettyClientSingletons.clientHandlerFactory;
import static io.opentelemetry.javaagent.instrumentation.netty.v4_1.NettyClientSingletons.sslInstrumenter;
import static net.bytebuddy.matcher.ElementMatchers.nameStartsWith;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;

import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPipeline;
import io.netty.handler.codec.http.HttpClientCodec;
import io.netty.handler.codec.http.HttpRequestDecoder;
import io.netty.handler.codec.http.HttpRequestEncoder;
import io.netty.handler.codec.http.HttpResponseDecoder;
import io.netty.handler.codec.http.HttpResponseEncoder;
import io.netty.handler.codec.http.HttpServerCodec;
import io.opentelemetry.instrumentation.netty.common.v4_0.internal.client.NettySslInstrumentationHandler;
import io.opentelemetry.javaagent.bootstrap.CallDepth;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import io.opentelemetry.javaagent.instrumentation.netty.common.v4_0.AbstractNettyChannelPipelineInstrumentation;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;

public class NettyChannelPipelineInstrumentation
    extends AbstractNettyChannelPipelineInstrumentation {

  @Override
  public void transform(TypeTransformer transformer) {
    super.transform(transformer);

    transformer.applyAdviceToMethod(
        nameStartsWith("add")
            .or(named("replace"))
            .and(takesArgument(1, String.class))
            .and(takesArgument(2, named("io.netty.channel.ChannelHandler"))),
        getClass().getName() + "$ChannelPipelineAddAdvice");
  }

  /**
   * When certain handlers are added to the pipeline, we want to add our corresponding tracing
   * handlers. If those handlers are later removed, we also remove our handlers.
   */
  @SuppressWarnings("unused")
  public static class ChannelPipelineAddAdvice {

    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static CallDepth trackCallDepth(@Advice.Argument(2) ChannelHandler handler) {
      // Previously we used one unique call depth tracker for all handlers, using
      // ChannelPipeline.class as a key.
      // The problem with this approach is that it does not work with netty's
      // io.netty.channel.ChannelInitializer which provides an `initChannel` that can be used to
      // `addLast` other handlers. In that case the depth would exceed 0 and handlers added from
      // initializers would not be considered.
      // Using the specific handler key instead of the generic ChannelPipeline.class will help us
      // both to handle such cases and avoid adding our additional handlers in case of internal
      // calls of `addLast` to other method overloads with a compatible signature.
      CallDepth callDepth = CallDepth.forClass(handler.getClass());
      callDepth.getAndIncrement();
      return callDepth;
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void addHandler(
        @Advice.This ChannelPipeline pipeline,
        @Advice.Argument(1) String handlerName,
        @Advice.Argument(2) ChannelHandler handler,
        @Advice.Enter CallDepth callDepth,
        @Advice.Thrown @Nullable Throwable throwable) {

      if (callDepth.decrementAndGet() > 0 || throwable != null) {
        return;
      }

      // don't add another instrumentation handler if there already is one attached
      if (CHANNEL_HANDLER.get(handler) != null) {
        return;
      }

      String name = handlerName;
      if (name == null) {
        ChannelHandlerContext context = pipeline.context(handler);
        if (context == null) {
          // probably a ChannelInitializer that was used and removed
          // see the comment above in @Advice.OnMethodEnter
          return;
        }
        name = context.name();
      }

      ChannelHandler ourHandler = null;
      boolean http2Codec = isHttp2StreamFrameToHttpObjectCodec(handler);
      // Server pipeline handlers
      if (handler instanceof HttpServerCodec) {
        ourHandler = NettyServerSingletons.createCombinedHandler();
        // Existing bom might not resolve netty-codec-http2 dependency even though it uses netty
        // 4.1.x
        // E.g. spring-cloud-starter-gateway:2.0.0.RELEASE, therefore, name comparison used to avoid
        // dependency issue in muzzle check.
      } else if (handler
          .getClass()
          .getName()
          .equals("io.netty.handler.codec.http2.HttpToHttp2ConnectionHandler")) {
        // HTTP/2
        ourHandler = NettyServerSingletons.createCombinedHandler();
      } else if (http2Codec) {
        // Latest HTTP/2 implementation
        ourHandler = NettyServerSingletons.createCombinedHandler();
      } else if (handler instanceof HttpRequestDecoder) {
        ourHandler = NettyServerSingletons.createRequestHandler();
      } else if (handler instanceof HttpResponseEncoder) {
        ourHandler = NettyServerSingletons.createCombinedHandler();
        // Client pipeline handlers
      } else if (handler instanceof HttpClientCodec) {
        ourHandler = clientHandlerFactory().createCombinedHandler();
      } else if (handler instanceof HttpRequestEncoder) {
        ourHandler = clientHandlerFactory().createRequestHandler();
      } else if (handler instanceof HttpResponseDecoder) {
        ourHandler = clientHandlerFactory().createResponseHandler();
        // the SslHandler lives in the netty-handler module, using class name comparison to avoid
        // adding a dependency
      } else if (handler.getClass().getName().equals("io.netty.handler.ssl.SslHandler")) {
        ourHandler = new NettySslInstrumentationHandler(sslInstrumenter(), handler);
      }

      if (ourHandler != null) {
        try {
          pipeline.addAfter(name, ourHandler.getClass().getName(), ourHandler);
          /*
           * Http2StreamFrameToHttpObjectCodec is sharable and single instance could be reused,
           * therefore, ourHandler should not be associated with that instance, otherwise, span will
           * be created only for the first HTTP/2 call.
           */
          if (!http2Codec) {
            // associate our handle with original handler so they could be removed together
            CHANNEL_HANDLER.set(handler, ourHandler);
          }
        } catch (IllegalArgumentException ignored) {
          // Prevented adding duplicate handlers.
        }
      }
    }

    private static boolean isHttp2StreamFrameToHttpObjectCodec(ChannelHandler handler) {
      return handler != null
          && handler
              .getClass()
              .getName()
              .equals("io.netty.handler.codec.http2.Http2StreamFrameToHttpObjectCodec");
    }
  }
}
