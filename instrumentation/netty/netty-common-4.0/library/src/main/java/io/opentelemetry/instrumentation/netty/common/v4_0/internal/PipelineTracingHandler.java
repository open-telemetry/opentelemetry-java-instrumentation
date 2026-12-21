/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.netty.common.v4_0.internal;

import io.netty.channel.ChannelHandler;
import java.util.function.Supplier;
import javax.annotation.Nullable;

/**
 * A tracing handler installed alongside another pipeline handler.
 *
 * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
 * at any time.
 */
public interface PipelineTracingHandler extends ChannelHandler, Supplier<ChannelHandler> {

  void setOriginalHandler(ChannelHandler handler);

  /** Returns the original pipeline handler, or {@code null} if there is no association. */
  @Override
  @Nullable
  ChannelHandler get();
}
