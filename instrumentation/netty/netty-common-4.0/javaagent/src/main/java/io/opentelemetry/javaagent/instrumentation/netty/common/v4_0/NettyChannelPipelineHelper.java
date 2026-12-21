/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.common.v4_0;

import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelPipeline;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.instrumentation.netty.common.v4_0.internal.PipelineTracingHandler;
import java.util.function.Supplier;
import javax.annotation.Nullable;

public final class NettyChannelPipelineHelper {

  // The pipeline owns the tracing handler. The virtual field must not retain it or its context.
  private static final VirtualField<ChannelHandler, String> TRACING_HANDLER_NAME =
      VirtualField.find(ChannelHandler.class, String.class, "nettyTracingHandlerName");

  public static void addTracingHandler(
      ChannelPipeline pipeline,
      @Nullable String baseName,
      ChannelHandler original,
      ChannelHandler tracingHandler) {
    String name = tracingHandler.getClass().getName();
    ((PipelineTracingHandler) tracingHandler).setOriginalHandler(original);
    if (baseName == null) {
      pipeline.addLast(name, tracingHandler);
    } else {
      pipeline.addAfter(baseName, name, tracingHandler);
    }
    TRACING_HANDLER_NAME.set(original, name);
  }

  @Nullable
  public static String tracingHandlerName(ChannelPipeline pipeline, ChannelHandler original) {
    String name = TRACING_HANDLER_NAME.get(original);
    if (name == null) {
      return null;
    }
    return associatedHandler(pipeline, original, name) != null ? name : null;
  }

  static boolean removeTracingHandler(ChannelPipeline pipeline, @Nullable ChannelHandler original) {
    if (original == null) {
      return false;
    }
    String name = TRACING_HANDLER_NAME.get(original);
    if (name == null) {
      return false;
    }
    ChannelHandler tracingHandler = associatedHandler(pipeline, original, name);
    if (tracingHandler != null) {
      pipeline.remove(tracingHandler);
    }
    TRACING_HANDLER_NAME.set(original, null);
    return true;
  }

  @Nullable
  private static ChannelHandler associatedHandler(
      ChannelPipeline pipeline, ChannelHandler original, String name) {
    ChannelHandler candidate = pipeline.get(name);
    // Netty and its integrations can load separate copies of the tracing handler interface.
    if (candidate instanceof Supplier<?>
        && name.equals(candidate.getClass().getName())
        && ((Supplier<?>) candidate).get() == original) {
      return candidate;
    }
    return null;
  }

  private NettyChannelPipelineHelper() {}
}
