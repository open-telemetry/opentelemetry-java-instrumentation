/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v4_0.client;

import static io.opentelemetry.javaagent.instrumentation.netty.v4_0.client.NettyClientSingletons.instrumenter;

import io.netty.channel.Channel;
import io.netty.channel.ChannelPromise;
import io.netty.handler.codec.PrematureChannelClosureException;
import io.netty.handler.codec.http.HttpResponse;
import io.netty.util.AttributeKey;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.netty.common.v4_0.internal.NettyCommonRequest;
import io.opentelemetry.javaagent.instrumentation.netty.v4_0.AttributeKeys;
import java.nio.channels.ClosedChannelException;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nullable;

public final class HttpClientRequestState {

  private static final AttributeKey<HttpClientRequestState> CLIENT_REQUEST_STATE =
      AttributeKeys.attributeKey(AttributeKeys.class.getName() + ".client-request-state");

  private final Context parentContext;
  private final Context context;
  private final NettyCommonRequest request;
  @Nullable private final ChannelPromise writePromise;
  private final AtomicBoolean ended = new AtomicBoolean();
  // Exception advice can finish a request outside the channel's event loop.
  @Nullable private volatile HttpResponse partialResponse;

  HttpClientRequestState(
      Context parentContext,
      Context context,
      NettyCommonRequest request,
      @Nullable ChannelPromise writePromise) {
    this.parentContext = parentContext;
    this.context = context;
    this.request = request;
    this.writePromise = writePromise;
  }

  void store() {
    request.getChannel().attr(CLIENT_REQUEST_STATE).set(this);
  }

  @Nullable
  static HttpClientRequestState get(Channel channel) {
    return channel.attr(CLIENT_REQUEST_STATE).get();
  }

  public static boolean endOnException(Channel channel, Throwable error) {
    HttpClientRequestState state = get(channel);
    if (state == null) {
      return false;
    }
    state.end(null, error);
    return true;
  }

  Context parentContext() {
    return parentContext;
  }

  void setPartialResponse(HttpResponse response) {
    partialResponse = response;
  }

  void end(@Nullable HttpResponse response, @Nullable Throwable error) {
    if (!ended.compareAndSet(false, true)) {
      return;
    }

    // A retry can already own the channel state.
    request.getChannel().attr(CLIENT_REQUEST_STATE).compareAndSet(this, null);
    if (writePromise != null
        && (error instanceof ClosedChannelException
            || error instanceof PrematureChannelClosureException)) {
      // The write failure is visible even if the promise's executor has not notified listeners.
      Throwable writeFailure = writePromise.cause();
      if (writeFailure != null) {
        error = writeFailure;
      }
    }
    instrumenter().end(context, request, response != null ? response : partialResponse, error);
  }
}
