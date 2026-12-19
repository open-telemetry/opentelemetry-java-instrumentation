/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.common.v4_0;

import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelPipeline;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.instrumentation.netty.common.v4_0.internal.client.NettySslInstrumentationHandler;
import javax.annotation.Nullable;

public final class NettyChannelPipelineHelper {

  private static final VirtualField<ChannelHandler, ChannelHandler> CHANNEL_HANDLER =
      VirtualField.find(ChannelHandler.class, ChannelHandler.class);

  public static boolean isSslHandler(ChannelHandler handler) {
    // SslHandler lives in netty-handler, which is not a required dependency.
    return handler.getClass().getName().equals("io.netty.handler.ssl.SslHandler");
  }

  @Nullable
  public static ChannelHandler getTracingHandler(ChannelPipeline pipeline, ChannelHandler handler) {
    if (!isSslHandler(handler)) {
      return CHANNEL_HANDLER.get(handler);
    }
    ChannelHandler tracingHandler = pipeline.get(NettySslInstrumentationHandler.class.getName());
    if (tracingHandler instanceof NettySslInstrumentationHandler
        && ((NettySslInstrumentationHandler) tracingHandler).wraps(handler)) {
      return tracingHandler;
    }
    return null;
  }

  public static void setTracingHandler(
      ChannelHandler handler, @Nullable ChannelHandler tracingHandler) {
    // The SSL tracing handler references the original handler, so use the pipeline as its owner.
    if (!isSslHandler(handler)) {
      CHANNEL_HANDLER.set(handler, tracingHandler);
    }
  }

  static boolean removeTracingHandler(ChannelPipeline pipeline, @Nullable ChannelHandler handler) {
    if (handler == null) {
      return false;
    }
    ChannelHandler tracingHandler = getTracingHandler(pipeline, handler);
    if (tracingHandler == null) {
      return false;
    }
    if (pipeline.context(tracingHandler) != null) {
      pipeline.remove(tracingHandler);
    }
    setTracingHandler(handler, null);
    return true;
  }

  private NettyChannelPipelineHelper() {}
}
