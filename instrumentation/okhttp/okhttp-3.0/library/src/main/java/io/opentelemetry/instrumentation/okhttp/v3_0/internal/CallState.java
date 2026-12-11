/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.okhttp.v3_0.internal;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.tooling.muzzle.NoMuzzle;
import javax.annotation.Nullable;
import okhttp3.Call;
import okhttp3.Interceptor;

final class CallState {
  private static final VirtualField<Call, CallState> STATES =
      VirtualField.find(Call.class, CallState.class);
  private static final boolean HAS_CALL = hasCall();
  static final ContextKey<CallState> CONTEXT_KEY = ContextKey.named("okhttp-call-state");

  final Context counter;
  @Nullable volatile Context exchange;

  CallState(Context counter) {
    this.counter = counter;
  }

  private static boolean hasCall() {
    try {
      Interceptor.Chain.class.getMethod("call");
      return true;
    } catch (NoSuchMethodException ignored) {
      return false;
    }
  }

  @Nullable
  static Call call(Interceptor.Chain chain) {
    return HAS_CALL ? getCall(chain) : null;
  }

  @NoMuzzle
  private static Call getCall(Interceptor.Chain chain) {
    return chain.call();
  }

  @Nullable
  static CallState get(@Nullable Call call) {
    return call == null ? null : STATES.get(call);
  }

  static void set(@Nullable Call call, @Nullable CallState state) {
    if (call != null) {
      STATES.set(call, state);
    }
  }
}
