/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.okhttp.v3_0.internal;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.internal.HttpClientRequestResendCountUtil;
import io.opentelemetry.instrumentation.api.internal.InstrumenterUtil;
import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;
import io.opentelemetry.instrumentation.api.semconv.http.HttpClientRequestResendCount;
import java.io.IOException;
import java.time.Instant;
import javax.annotation.Nullable;
import okhttp3.Call;
import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class ConnectionErrorSpanInterceptor implements Interceptor {

  private static final ScopedThreadValue<CallState> currentCall = new ScopedThreadValue<>();

  private final Instrumenter<Chain, Response> instrumenter;

  public ConnectionErrorSpanInterceptor(Instrumenter<Chain, Response> instrumenter) {
    this.instrumenter = instrumenter;
  }

  @Override
  public Response intercept(Chain chain) throws IOException {
    Request request = chain.request();
    // Keep counters out of application contexts, and allocate a fresh one even for nested calls.
    Context counter = HttpClientRequestResendCount.initialize(Context.root());
    Context parentContext = HttpClientRequestResendCountUtil.copyTo(counter, Context.current());
    Call call = CallState.call(chain);
    CallState previousState = CallState.get(call);
    CallState state = new CallState(counter);
    CallState.set(call, state);
    CallState previous = currentCall.set(state);
    Response response = null;
    Throwable error = null;
    Instant startTime = Instant.now();
    try (Scope ignored =
        call == null ? Context.current().with(CallState.CONTEXT_KEY, state).makeCurrent() : null) {
      response = chain.proceed(request);
      return response;
    } catch (Throwable t) {
      error = t;
      throw t;
    } finally {
      currentCall.restore(previous);
      CallState.set(call, previousState);
      // only create a span when there wasn't any HTTP request
      if (HttpClientRequestResendCount.get(parentContext) == 0) {
        if (instrumenter.shouldStart(parentContext, chain)) {
          InstrumenterUtil.startAndEnd(
              instrumenter, parentContext, chain, response, error, startTime, Instant.now());
        }
      }
    }
  }

  static Context withResendCount(Chain chain, Context parent) {
    CallState state = state(chain);
    if (state == null) {
      state = currentCall.get();
    }
    Context counter = state == null ? null : state.counter;
    return counter == null ? parent : HttpClientRequestResendCountUtil.copyTo(counter, parent);
  }

  @Nullable
  static CallState state(Chain chain) {
    Call call = CallState.call(chain);
    if (call != null) {
      return CallState.get(call);
    }
    CallState state = currentCall.get();
    return state == null ? Context.current().get(CallState.CONTEXT_KEY) : state;
  }
}
