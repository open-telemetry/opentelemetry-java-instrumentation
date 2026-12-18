/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.rxjava.common.v1_0;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import rx.Observable;
import rx.OpenTelemetryTracingUtil;
import rx.Subscriber;

/**
 * Traces subscriptions to an observable with a caller-supplied {@link Instrumenter}. Each
 * subscription uses the context that was current when this wrapper was constructed as its parent.
 */
public final class TracedOnSubscribe<T, REQUEST> implements Observable.OnSubscribe<T> {
  private final Observable.OnSubscribe<T> delegate;
  private final Instrumenter<REQUEST, ?> instrumenter;
  private final Supplier<REQUEST> requestFactory;
  private final Context parentContext;

  public static <T, REQUEST> Observable.OnSubscribe<T> perSubscription(
      Observable<T> originalObservable,
      Instrumenter<REQUEST, ?> instrumenter,
      Supplier<REQUEST> requestFactory) {
    return new TracedOnSubscribe<>(originalObservable, instrumenter, requestFactory);
  }

  public TracedOnSubscribe(
      Observable<T> originalObservable, Instrumenter<REQUEST, ?> instrumenter, REQUEST request) {
    delegate = OpenTelemetryTracingUtil.extractOnSubscribe(originalObservable);
    this.instrumenter = instrumenter;
    this.requestFactory = () -> request;
    parentContext = Context.current();
  }

  private TracedOnSubscribe(
      Observable<T> originalObservable,
      Instrumenter<REQUEST, ?> instrumenter,
      Supplier<REQUEST> requestFactory) {
    delegate = OpenTelemetryTracingUtil.extractOnSubscribe(originalObservable);
    this.instrumenter = instrumenter;
    this.requestFactory = requestFactory;
    parentContext = Context.current();
  }

  @Override
  public void call(Subscriber<? super T> subscriber) {
    /*
    TODO: can't really call shouldStart() - couchbase async instrumentation nests CLIENT calls
    which normally should happen in a sequence
    InstrumentationTypes to the rescue?

    if (!instrumenter.shouldStart(parentContext, request)) {
      delegate.call(subscriber);
      return;
    }
     */

    REQUEST request = requestFactory.get();
    Context context = instrumenter.start(parentContext, request);
    AtomicReference<Context> contextRef = new AtomicReference<>(context);
    try (Scope ignored = context.makeCurrent()) {
      delegate.call(
          new TracedSubscriber<>(subscriber, instrumenter, contextRef, request, parentContext));
    } catch (Throwable t) {
      Context spanContext = contextRef.getAndSet(null);
      if (spanContext != null) {
        instrumenter.end(spanContext, request, null, t);
      }
      throw t;
    }
  }
}
