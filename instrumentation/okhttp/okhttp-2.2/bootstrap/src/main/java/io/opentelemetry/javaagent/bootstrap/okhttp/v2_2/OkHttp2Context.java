/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.okhttp.v2_2;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import javax.annotation.Nullable;

public final class OkHttp2Context {
  private static final ContextKey<Context> INTERCEPTOR_CONTEXT =
      ContextKey.named("okhttp-2.2-interceptor-context");

  public static Context withApplicationContext(Context context, Context applicationContext) {
    return context.with(INTERCEPTOR_CONTEXT, applicationContext);
  }

  @Nullable
  public static Context applicationContext(Context context) {
    return context.get(INTERCEPTOR_CONTEXT);
  }

  private OkHttp2Context() {}
}
