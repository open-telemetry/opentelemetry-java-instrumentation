/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v4_0.client;

import static io.opentelemetry.javaagent.instrumentation.netty.v4_0.client.NettyClientSingletons.instrumenter;

import io.netty.channel.Channel;
import io.netty.handler.codec.http.HttpResponse;
import io.netty.util.AttributeKey;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.netty.common.v4_0.internal.NettyCommonRequest;
import io.opentelemetry.javaagent.instrumentation.netty.v4_0.AttributeKeys;
import javax.annotation.Nullable;

public final class HttpClientRequestState {

  private static final AttributeKey<HttpClientRequestState> CLIENT_REQUEST_STATE =
      AttributeKeys.attributeKey(AttributeKeys.class.getName() + ".client-request-state");

  private final Context parentContext;
  private final Context context;
  private final NettyCommonRequest request;
  // Exception advice can finish a request outside the channel's event loop.
  @Nullable private volatile HttpResponse partialResponse;

  HttpClientRequestState(Context parentContext, Context context, NettyCommonRequest request) {
    this.parentContext = parentContext;
    this.context = context;
    this.request = request;
  }

  void store() {
    request.getChannel().attr(CLIENT_REQUEST_STATE).set(this);
  }

  @Nullable
  static HttpClientRequestState get(Channel channel) {
    return channel.attr(CLIENT_REQUEST_STATE).get();
  }

  @Nullable
  private static HttpClientRequestState take(Channel channel) {
    return channel.attr(CLIENT_REQUEST_STATE).getAndSet(null);
  }

  public static boolean endOnException(Channel channel, Throwable error) {
    HttpClientRequestState state = take(channel);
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

  void endIfCurrent(@Nullable HttpResponse response, @Nullable Throwable error) {
    if (request.getChannel().attr(CLIENT_REQUEST_STATE).compareAndSet(this, null)) {
      end(response, error);
    }
  }

  private void end(@Nullable HttpResponse response, @Nullable Throwable error) {
    instrumenter().end(context, request, response != null ? response : partialResponse, error);
  }
}
