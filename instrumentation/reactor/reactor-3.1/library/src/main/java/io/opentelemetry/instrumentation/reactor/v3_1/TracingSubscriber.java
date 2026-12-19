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
import java.util.function.Supplier;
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
  private final boolean hasContextToPropagate;
  private final boolean subscriptionContextCaptureDisabled;

  public TracingSubscriber(Subscriber<? super T> subscriber, Context ctx) {
    this(subscriber, ctx, null, true);
  }

  /**
   * Wraps callbacks with the stored context, or with the supplied fallback. Disabling implicit
   * subscription context capture does not suppress the supplied fallback.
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
    this.subscriptionContextCaptureDisabled =
        storedContext == null
            && ContextPropagationOperator.isSubscriptionContextCaptureDisabled(ctx);
    if (storedContext != null) {
      this.traceContext = storedContext;
    } else if (captureImplicitly && !subscriptionContextCaptureDisabled) {
      this.traceContext = io.opentelemetry.context.Context.current();
    } else {
      this.traceContext = contextToPropagate;
    }
    this.hasContextToPropagate =
        traceContext != null && traceContext != io.opentelemetry.context.Context.root();
  }

  @Override
  public void onSubscribe(Subscription subscription) {
    try (Scope ignore = openScope()) {
      subscriber.onSubscribe(subscription);
    }
  }

  @Override
  public void onNext(T o) {
    try (Scope ignore = openScope()) {
      subscriber.onNext(o);
    }
  }

  @Override
  public void onError(Throwable throwable) {
    Supplier<Scope> scopeSupplier;
    if (!hasContextToPropagate
        && !subscriptionContextCaptureDisabled
        && (fluxRetrySubscriberClass == subscriber.getClass()
            || fluxRetryWhenSubscriberClass == subscriber.getClass())) {
      // clear context for retry to avoid having retried operations run with currently active
      // context as parent context
      scopeSupplier = () -> openScope(io.opentelemetry.context.Context.root());
    } else {
      scopeSupplier = () -> openScope();
    }
    try (Scope ignore = scopeSupplier.get()) {
      subscriber.onError(throwable);
    }
  }

  @Override
  public void onComplete() {
    try (Scope ignore = openScope()) {
      subscriber.onComplete();
    }
  }

  @Override
  public Context currentContext() {
    return context;
  }

  @Nullable
  private Scope openScope() {
    return openScope(hasContextToPropagate ? traceContext : null);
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
