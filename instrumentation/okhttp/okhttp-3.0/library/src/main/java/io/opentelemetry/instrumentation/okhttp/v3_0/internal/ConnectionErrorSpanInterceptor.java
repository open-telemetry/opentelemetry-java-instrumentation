/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.okhttp.v3_0.internal;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.internal.InstrumenterUtil;
import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;
import io.opentelemetry.instrumentation.api.semconv.http.HttpClientRequestResendCount;
import java.io.IOException;
import java.time.Instant;
import javax.annotation.Nullable;
import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class ConnectionErrorSpanInterceptor implements Interceptor {

  private static final ScopedThreadValue<Context> currentCall = new ScopedThreadValue<>();

  private final Instrumenter<Chain, Response> instrumenter;

  public ConnectionErrorSpanInterceptor(Instrumenter<Chain, Response> instrumenter) {
    this.instrumenter = instrumenter;
  }

  @Override
  public Response intercept(Chain chain) throws IOException {
    Request request = chain.request();
    // Keep counters out of application contexts, and allocate a fresh one even for nested calls.
    Context counter = HttpClientRequestResendCount.initialize(Context.root());
    Context parentContext = new CallContext(Context.current(), counter);
    Context previous = currentCall.set(counter);
    Response response = null;
    Throwable error = null;
    Instant startTime = Instant.now();
    try {
      response = chain.proceed(request);
      return response;
    } catch (Throwable t) {
      error = t;
      throw t;
    } finally {
      currentCall.restore(previous);
      // only create a span when there wasn't any HTTP request
      if (HttpClientRequestResendCount.get(parentContext) == 0) {
        if (instrumenter.shouldStart(parentContext, chain)) {
          InstrumenterUtil.startAndEnd(
              instrumenter, parentContext, chain, response, error, startTime, Instant.now());
        }
      }
    }
  }

  static Context withResendCount(Context parent) {
    Context counter = currentCall.get();
    return counter == null ? parent : new CallContext(parent, counter);
  }

  private static final class CallContext implements Context {
    private final Context parent;
    private final Context counter;

    private CallContext(Context parent, Context counter) {
      this.parent = parent;
      this.counter = counter;
    }

    @Override
    @Nullable
    public <V> V get(ContextKey<V> key) {
      V value = counter.get(key);
      return value == null ? parent.get(key) : value;
    }

    @Override
    public <V> Context with(ContextKey<V> key, V value) {
      return new CallContext(parent.with(key, value), counter.with(key, value));
    }
  }
}
