/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v4_0.client;

import io.netty.channel.ChannelHandler;
import io.netty.channel.CombinedChannelDuplexHandler;
import io.opentelemetry.instrumentation.netty.common.v4_0.internal.PipelineTracingHandler;
import javax.annotation.Nullable;

public class HttpClientTracingHandler
    extends CombinedChannelDuplexHandler<
        HttpClientResponseTracingHandler, HttpClientRequestTracingHandler>
    implements PipelineTracingHandler {

  @Nullable private ChannelHandler originalHandler;

  public HttpClientTracingHandler() {
    super(new HttpClientResponseTracingHandler(), new HttpClientRequestTracingHandler());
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
