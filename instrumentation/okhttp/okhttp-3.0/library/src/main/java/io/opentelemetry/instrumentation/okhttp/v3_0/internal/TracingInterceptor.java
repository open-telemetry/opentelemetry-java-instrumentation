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
    Context parentContext = Context.current();

    if (!instrumenter.shouldStart(parentContext, chain)) {
      return proceed(chain, request, null);
    }

    Context context = instrumenter.start(parentContext, chain);
    request = injectContextToRequest(request, context);

    Response response;
    try {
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
    // Inject before user interceptors, but don't activate the span around their code. The
    // last network interceptor restores the outgoing context for the transport alone.
    Context previous = currentExchange.set(context);
    try {
      return chain.proceed(request);
    } finally {
      currentExchange.restore(previous);
    }
  }

  private Response interceptTransport(Chain chain) throws IOException {
    Context context = currentExchange.get();
    if (context == null) {
      return chain.proceed(chain.request());
    }
    try (Scope ignored = context.makeCurrent()) {
      return chain.proceed(chain.request());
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
