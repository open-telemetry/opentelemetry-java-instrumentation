/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.redisson.common.v3_0;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ContextPropagatingCompletableFutureTest {

  private static final ContextKey<String> KEY = ContextKey.named("test-context");

  private final Context caller = Context.root().with(KEY, "caller");
  private final DelayedFuture<String> delegate = new DelayedFuture<>();
  private final CompletableFuture<String> wrapper =
      ContextPropagatingCompletableFuture.wrap(delegate, caller);

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void connectionIsAvailableWhenCancellationLoses(boolean exceptionally) {
    CompletableFuture<Context> observed = wrapper.thenApply(value -> Context.current());
    delegate.complete("connection");
    assertThat(wrapper).isNotDone();

    Context timer = Context.root().with(KEY, "timer");
    try (Scope ignored = timer.makeCurrent()) {
      assertThat(cancel(exceptionally)).isFalse();
      assertThat(wrapper).isCompletedWithValue("connection");
      assertThat(observed).isCompletedWithValue(caller);
      assertThat(Context.current()).isSameAs(timer);
    }

    delegate.completion.run();
    assertThat(wrapper).isCompletedWithValue("connection");
  }

  @Test
  void preservesDelegateCancellationBeforeCallbackRuns() {
    delegate.cancel(false);

    assertThat(wrapper.completeExceptionally(new CancellationException())).isFalse();
    assertThat(wrapper).isCancelled();
  }

  @Test
  void preservesFailureWhenCancellationLoses() {
    IllegalStateException failure = new IllegalStateException("connection failed");
    delegate.completeExceptionally(failure);

    assertThat(wrapper.cancel(false)).isFalse();
    assertThat(wrapper).isCompletedExceptionally();
    assertThat(wrapper.handle((value, error) -> error).join()).isSameAs(failure);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void cancellationWinsBeforeConnectionArrives(boolean exceptionally) {
    assertThat(cancel(exceptionally)).isTrue();
    assertThat(delegate).isCancelled();
    assertThat(wrapper).isCancelled();
    delegate.completion.run();
    assertThat(wrapper).isCancelled();
  }

  private boolean cancel(boolean exceptionally) {
    return exceptionally
        ? wrapper.completeExceptionally(new CancellationException())
        : wrapper.cancel(false);
  }

  // Delay callbacks registered before completion, leaving the delegate's result visible.
  private static final class DelayedFuture<T> extends CompletableFuture<T> {
    private Runnable completion;

    @Override
    public CompletableFuture<T> whenComplete(BiConsumer<? super T, ? super Throwable> action) {
      return isDone()
          ? super.whenComplete(action)
          : super.whenCompleteAsync(action, task -> completion = task);
    }
  }
}
