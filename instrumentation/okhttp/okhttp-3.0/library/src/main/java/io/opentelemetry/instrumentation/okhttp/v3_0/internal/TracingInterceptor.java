/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.okhttp.v3_0.internal;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;
import java.io.IOException;
import javax.annotation.Nullable;
import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class TracingInterceptor implements Interceptor {

  private final Instrumenter<Chain, Response> instrumenter;
  private final ContextPropagators propagators;
  private final ScopedThreadValue<Context> currentExchange = new ScopedThreadValue<>();
  private final Interceptor transportInterceptor = this::interceptTransport;

  public TracingInterceptor(
      Instrumenter<Chain, Response> instrumenter, ContextPropagators propagators) {
    this.instrumenter = instrumenter;
    this.propagators = propagators;
  }

  public Interceptor getTransportInterceptor() {
    return transportInterceptor;
  }

  @Override
  public Response intercept(Chain chain) throws IOException {
    Request request = chain.request();
    Context parentContext =
        ConnectionErrorSpanInterceptor.withResendCount(chain, Context.current());

    if (!instrumenter.shouldStart(parentContext, chain)) {
      return proceed(chain, request, null);
    }

    Context context = instrumenter.start(parentContext, chain);
    Response response;
    try {
      request = injectContextToRequest(request, context);
      response = proceed(chain, request, context);
    } catch (Throwable t) {
      instrumenter.end(context, chain, null, t);
      throw t;
    }
    instrumenter.end(context, chain, response, null);
    return response;
  }

  private Response proceed(Chain chain, Request request, @Nullable Context context)
      throws IOException {
    // Propagate early, but scope only transport work under the outgoing span.
    CallState state = ConnectionErrorSpanInterceptor.state(chain);
    Context previousExchange = state == null ? null : state.exchange;
    if (state != null) {
      state.exchange = context;
    }
    Context previous = currentExchange.set(context);
    try {
      return chain.proceed(request);
    } finally {
      currentExchange.restore(previous);
      if (state != null) {
        state.exchange = previousExchange;
      }
    }
  }

  private Response interceptTransport(Chain chain) throws IOException {
    CallState state = ConnectionErrorSpanInterceptor.state(chain);
    Context context = state == null ? currentExchange.get() : state.exchange;
    if (context == null) {
      return chain.proceed(chain.request());
    }
    Context callerContext = Context.current();
    Request request = chain.request();
    RequestBody body = request.body();
    Request transportRequest =
        body == null
            ? request
            : request
                .newBuilder()
                .method(request.method(), ContextRequestBody.wrap(body, callerContext))
                .build();
    try (Scope ignored = context.makeCurrent()) {
      Response response = chain.proceed(transportRequest);
      return body == null ? response : response.newBuilder().request(request).build();
    }
  }

  // Context injection is handled manually because OkHttp Request is immutable.
  private Request injectContextToRequest(Request request, Context context) {
    Request.Builder requestBuilder = request.newBuilder();
    propagators
        .getTextMapPropagator()
        .inject(context, requestBuilder, RequestHeaderSetter.INSTANCE);
    return requestBuilder.build();
  }
}
