/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.netty.v4_1.internal.server;

import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelInboundHandler;
import io.netty.channel.ChannelOutboundHandler;
import io.netty.channel.CombinedChannelDuplexHandler;
import io.netty.handler.codec.http.HttpResponse;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.netty.common.v4_0.internal.NettyCommonRequest;
import io.opentelemetry.instrumentation.netty.common.v4_0.internal.PipelineTracingHandler;
import io.opentelemetry.instrumentation.netty.v4_1.internal.ProtocolEventHandler;
import javax.annotation.Nullable;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public class HttpServerTracingHandler
    extends CombinedChannelDuplexHandler<ChannelInboundHandler, ChannelOutboundHandler>
    implements PipelineTracingHandler {

  @Nullable private ChannelHandler originalHandler;

  public HttpServerTracingHandler(
      Instrumenter<NettyCommonRequest, HttpResponse> instrumenter,
      HttpServerResponseBeforeCommitHandler responseBeforeCommitHandler,
      ProtocolEventHandler protocolEventHandler) {
    super(
        new HttpServerRequestTracingHandler(instrumenter),
        new HttpServerResponseTracingHandler(
            instrumenter, responseBeforeCommitHandler, protocolEventHandler));
  }

  @Override
  public void setOriginalHandler(ChannelHandler handler) {
    originalHandler = handler;
  }

  @Override
  @Nullable
  public ChannelHandler get() {
    return originalHandler;
  }
}
