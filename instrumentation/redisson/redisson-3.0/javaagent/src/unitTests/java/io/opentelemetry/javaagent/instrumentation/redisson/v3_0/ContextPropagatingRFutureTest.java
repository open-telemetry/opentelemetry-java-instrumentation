/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.redisson.v3_0;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import org.junit.jupiter.api.Test;
import org.redisson.api.RFuture;
import org.redisson.misc.RedissonPromise;

class ContextPropagatingRFutureTest {

  private static final ContextKey<String> KEY = ContextKey.named("test-context");

  private final Context caller = Context.root().with(KEY, "caller");
  private final DelayedPromise<String> delegate = new DelayedPromise<>();
  private final RFuture<String> wrapper = ContextPropagatingRFuture.wrap(delegate, caller);

  @Test
  void connectionIsAvailableWhenCancellationLoses() {
    CompletableFuture<Context> observed =
        wrapper.thenApply(value -> Context.current()).toCompletableFuture();
    delegate.trySuccess("connection");
    assertThat(wrapper.isDone()).isFalse();

    Context timer = Context.root().with(KEY, "timer");
    try (Scope ignored = timer.makeCurrent()) {
      assertThat(wrapper.cancel(false)).isFalse();
      assertThat(wrapper.isDone()).isTrue();
      assertThat(wrapper.isSuccess()).isTrue();
      assertThat(wrapper.getNow()).isEqualTo("connection");
      assertThat(observed).isCompletedWithValue(caller);
      assertThat(Context.current()).isSameAs(timer);
    }

    delegate.completion.run();
    assertThat(wrapper.getNow()).isEqualTo("connection");
  }

  @Test
  void preservesDelegateCancellationBeforeCallbackRuns() {
    delegate.cancel(false);

    assertThat(wrapper.cancel(false)).isFalse();
    assertThat(wrapper.isCancelled()).isTrue();
  }

  @Test
  void preservesFailureWhenCancellationLoses() {
    IllegalStateException failure = new IllegalStateException("connection failed");
    delegate.tryFailure(failure);

    assertThat(wrapper.cancel(false)).isFalse();
    assertThat(wrapper.isDone()).isTrue();
    assertThat(wrapper.cause()).isSameAs(failure);
  }

  @Test
  void uncancellablePromiseRemainsPending() {
    delegate.setUncancellable();
    assertThat(wrapper.cancel(false)).isFalse();
    assertThat(wrapper.isDone()).isFalse();

    delegate.trySuccess("connection");
    delegate.completion.run();
    assertThat(wrapper.getNow()).isEqualTo("connection");
  }

  @Test
  void cancellationWinsBeforeConnectionArrives() {
    assertThat(wrapper.cancel(false)).isTrue();
    assertThat(delegate).isCancelled();
    assertThat(wrapper.isCancelled()).isTrue();
    delegate.completion.run();
    assertThat(wrapper.isCancelled()).isTrue();
  }

  // A Redisson promise can publish its result before its CompletionStage callbacks run.
  private static final class DelayedPromise<T> extends RedissonPromise<T> {
    private Runnable completion;

    @Override
    public CompletableFuture<T> whenComplete(BiConsumer<? super T, ? super Throwable> action) {
      return super.whenCompleteAsync(action, task -> completion = task);
    }
  }
}
