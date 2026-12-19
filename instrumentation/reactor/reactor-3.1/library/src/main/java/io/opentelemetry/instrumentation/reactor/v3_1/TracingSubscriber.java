/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

// Includes work from:
/*
 * Copyright 2018 The OpenTracing Authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except
 * in compliance with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the License
 * is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express
 * or implied. See the License for the specific language governing permissions and limitations under
 * the License.
 */

package io.opentelemetry.instrumentation.reactor.v3_1;

import io.opentelemetry.context.Scope;
import javax.annotation.Nullable;
import org.reactivestreams.Subscriber;
import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;
import reactor.util.context.Context;

// Based on OpenTracing's TracedSubscriber, adapted for OpenTelemetry context. Comparison source:
// https://github.com/opentracing-contrib/java-reactor/blob/79752079162f1569779ba8d8fe33a16e4d91e984/src/main/java/io/opentracing/contrib/reactor/TracedSubscriber.java
public class TracingSubscriber<T> implements CoreSubscriber<T> {
  @Nullable private static final Class<?> fluxRetrySubscriberClass = getFluxRetrySubscriberClass();

  @Nullable
  private static final Class<?> fluxRetryWhenSubscriberClass = getFluxRetryWhenSubscriberClass();

  @Nullable private final io.opentelemetry.context.Context traceContext;
  private final Subscriber<? super T> subscriber;
  private final Context context;

  /**
   * Wraps callbacks with the stored OpenTelemetry context, including root. If no context is stored,
   * captures the current context unless subscription capture is disabled. An implicitly captured
   * root leaves the signal-time context unchanged.
   */
  public TracingSubscriber(Subscriber<? super T> subscriber, Context ctx) {
    this(subscriber, ctx, null, true);
  }

  /**
   * Wraps callbacks with the stored OpenTelemetry context, or with the supplied fallback if none is
   * stored. Either can be root. Disabling implicit subscription context capture does not suppress
   * the supplied fallback.
   */
  public TracingSubscriber(
      Subscriber<? super T> subscriber,
      Context ctx,
      io.opentelemetry.context.Context contextToPropagate) {
    this(subscriber, ctx, contextToPropagate, false);
  }

  private TracingSubscriber(
      Subscriber<? super T> subscriber,
      Context ctx,
      @Nullable io.opentelemetry.context.Context contextToPropagate,
      boolean captureImplicitly) {
    this.subscriber = subscriber;
    this.context = ctx;
    io.opentelemetry.context.Context storedContext =
        ContextPropagationOperator.getOpenTelemetryContext(ctx, null);
    if (storedContext != null) {
      this.traceContext = storedContext;
    } else if (captureImplicitly
        && !ContextPropagationOperator.isSubscriptionContextCaptureDisabled(ctx)) {
      io.opentelemetry.context.Context current = io.opentelemetry.context.Context.current();
      this.traceContext = current == io.opentelemetry.context.Context.root() ? null : current;
    } else {
      this.traceContext = contextToPropagate;
    }
  }

  @Override
  public void onSubscribe(Subscription subscription) {
    try (Scope ignore = openScope(traceContext)) {
      subscriber.onSubscribe(subscription);
    }
  }

  @Override
  public void onNext(T o) {
    try (Scope ignore = openScope(traceContext)) {
      subscriber.onNext(o);
    }
  }

  @Override
  public void onError(Throwable throwable) {
    io.opentelemetry.context.Context errorContext = traceContext;
    if (errorContext == null
        && (fluxRetrySubscriberClass == subscriber.getClass()
            || fluxRetryWhenSubscriberClass == subscriber.getClass())
        && !ContextPropagationOperator.isSubscriptionContextCaptureDisabled(context)) {
      // clear context for retry to avoid having retried operations run with currently active
      // context as parent context
      errorContext = io.opentelemetry.context.Context.root();
    }
    try (Scope ignore = openScope(errorContext)) {
      subscriber.onError(throwable);
    }
  }

  @Override
  public void onComplete() {
    try (Scope ignore = openScope(traceContext)) {
      subscriber.onComplete();
    }
  }

  @Override
  public Context currentContext() {
    return context;
  }

  @Nullable
  private static Scope openScope(@Nullable io.opentelemetry.context.Context context) {
    return context != null ? context.makeCurrent() : null;
  }

  @Nullable
  private static Class<?> getFluxRetrySubscriberClass() {
    try {
      return Class.forName("reactor.core.publisher.FluxRetry$RetrySubscriber");
    } catch (ClassNotFoundException ignored) {
      return null;
    }
  }

  @Nullable
  private static Class<?> getFluxRetryWhenSubscriberClass() {
    try {
      return Class.forName("reactor.core.publisher.FluxRetryWhen$RetryWhenMainSubscriber");
    } catch (ClassNotFoundException ignored) {
      return null;
    }
  }
}
