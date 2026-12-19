/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.reactor.v3_1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.reactivestreams.Subscriber;
import org.reactivestreams.Subscription;

class TracingSubscriberTest {
  private static final Context SIGNAL_CONTEXT =
      Context.root().with(ContextKey.named("key"), "signal");

  @Test
  void explicitRootFallbackOverridesSignalContextEvenWhenCaptureIsDisabled() {
    assertCallbackContext(
        ContextPropagationOperator.withoutSubscriptionContextCapture(
            reactor.util.context.Context.empty()),
        Context.root());
  }

  @Test
  void storedRootTakesPrecedenceOverExplicitFallback() {
    assertCallbackContext(
        ContextPropagationOperator.storeOpenTelemetryContext(
            reactor.util.context.Context.empty(), Context.root()),
        SIGNAL_CONTEXT);
  }

  @Test
  void restoresSignalContextWhenCallbackThrows() {
    IllegalStateException failure = new IllegalStateException("callback failed");
    TracingSubscriber<String> subscriber =
        new TracingSubscriber<>(
            subscriber(value -> {
              assertThat(Context.current()).isSameAs(Context.root());
              throw failure;
            }),
            reactor.util.context.Context.empty(),
            Context.root());
    try (Scope ignored = SIGNAL_CONTEXT.makeCurrent()) {
      assertThatThrownBy(() -> subscriber.onNext("value")).isSameAs(failure);
      assertThat(Context.current()).isSameAs(SIGNAL_CONTEXT);
    }
  }

  private static void assertCallbackContext(
      reactor.util.context.Context reactorContext, Context fallback) {
    TracingSubscriber<String> subscriber =
        new TracingSubscriber<>(
            subscriber(value -> assertThat(Context.current()).isSameAs(Context.root())),
            reactorContext,
            fallback);
    try (Scope ignored = SIGNAL_CONTEXT.makeCurrent()) {
      subscriber.onNext("value");
      assertThat(Context.current()).isSameAs(SIGNAL_CONTEXT);
    }
  }

  private static Subscriber<String> subscriber(Consumer<String> onNext) {
    return new Subscriber<String>() {
      @Override
      public void onSubscribe(Subscription subscription) {}

      @Override
      public void onNext(String value) {
        onNext.accept(value);
      }

      @Override
      public void onError(Throwable error) {
        throw new AssertionError(error);
      }

      @Override
      public void onComplete() {}
    };
  }
}
