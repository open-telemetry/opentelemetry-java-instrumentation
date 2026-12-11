/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.semconv.http;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.internal.HttpClientRequestResendCountUtil;
import java.util.concurrent.atomic.AtomicIntegerFieldUpdater;

/**
 * A helper that keeps track of the count of the HTTP request resend attempts.
 *
 * @since 2.0.0
 */
public final class HttpClientRequestResendCount {

  private static final AtomicIntegerFieldUpdater<HttpClientRequestResendCount> resendsUpdater =
      AtomicIntegerFieldUpdater.newUpdater(HttpClientRequestResendCount.class, "resends");

  /**
   * Initializes the HTTP request resend counter.
   *
   * <p>Note that this must be called on a {@code context} that is the parent of all the outgoing
   * HTTP request send attempts; this class is meant to be used before the {@link Instrumenter} is
   * used, so that the resend counter is shared across all the resends.
   */
  public static Context initialize(Context context) {
    if (HttpClientRequestResendCountUtil.get(context) != null) {
      return context;
    }
    return HttpClientRequestResendCountUtil.with(context, new HttpClientRequestResendCount());
  }

  /**
   * Returns the count of the already made attempts to send an HTTP request; 0 if this is the first
   * send attempt.
   */
  public static int get(Context context) {
    HttpClientRequestResendCount resend = HttpClientRequestResendCountUtil.get(context);
    return resend == null ? 0 : resend.resends;
  }

  static int getAndIncrement(Context context) {
    HttpClientRequestResendCount resend = HttpClientRequestResendCountUtil.get(context);
    if (resend == null) {
      return 0;
    }
    return resendsUpdater.getAndIncrement(resend);
  }

  @SuppressWarnings("unused") // it actually is used by the resendsUpdater
  private volatile int resends = 0;

  private HttpClientRequestResendCount() {}
}
