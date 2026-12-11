/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.internal;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.instrumentation.api.semconv.http.HttpClientRequestResendCount;
import javax.annotation.Nullable;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class HttpClientRequestResendCountUtil {

  private static final ContextKey<HttpClientRequestResendCount> KEY =
      ContextKey.named("opentelemetry-http-client-resend-key");

  @Nullable
  public static HttpClientRequestResendCount get(Context context) {
    return context.get(KEY);
  }

  public static Context with(Context context, HttpClientRequestResendCount counter) {
    return context.with(KEY, counter);
  }

  /** Copies an initialized counter without replacing the target's other context values. */
  public static Context copyTo(Context source, Context target) {
    HttpClientRequestResendCount counter = get(source);
    return counter == null ? target : with(target, counter);
  }

  private HttpClientRequestResendCountUtil() {}
}
