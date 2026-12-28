/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.redisson.common.v3_0;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import javax.annotation.Nullable;

public final class ContextPropagatingCompletableFuture<T> extends CompletableFuture<T> {

  private final CompletableFuture<T> delegate;
  @Nullable private volatile BiConsumer<T, Throwable> completion;

  private ContextPropagatingCompletableFuture(CompletableFuture<T> delegate, Context context) {
    this.delegate = delegate;
    completion =
        (result, error) -> {
          try (Scope ignored = context.makeCurrent()) {
            if (delegate.isCancelled()) {
              cancelFromDelegate();
            } else if (error != null) {
              super.completeExceptionally(error);
            } else {
              complete(result);
            }
          }
          // Release the captured context only after the wrapper has published the outcome.
          completion = null;
        };
    delegate.whenComplete(completion);
  }

  public static <T> CompletableFuture<T> wrap(CompletableFuture<T> delegate, Context context) {
    if (context == Context.root() || delegate instanceof ContextPropagatingCompletableFuture) {
      return delegate;
    }
    return new ContextPropagatingCompletableFuture<>(delegate, context);
  }

  @Override
  public boolean cancel(boolean mayInterruptIfRunning) {
    // Cancel the delegate first so that it remains the source of truth for connection acquisition.
    if (!delegate.cancel(mayInterruptIfRunning)) {
      completeIfDelegateDone();
      return false;
    }
    cancelFromDelegate();
    return true;
  }

  @Override
  public boolean completeExceptionally(Throwable error) {
    if (error instanceof CancellationException) {
      // Redisson 3.26+ cancels connection acquisition by completing the future exceptionally.
      if (!delegate.completeExceptionally(error)) {
        completeIfDelegateDone();
        return false;
      }
      super.completeExceptionally(error);
      return true;
    }
    return super.completeExceptionally(error);
  }

  private void completeIfDelegateDone() {
    // Redisson checks isDone() immediately after a failed cancellation. The original callback
    // may still be running, so replay the completed delegate's outcome on the retry thread.
    BiConsumer<T, Throwable> completion = this.completion;
    if (completion != null && !isDone() && delegate.isDone()) {
      delegate.whenComplete(completion);
    }
  }

  private boolean cancelFromDelegate() {
    return super.cancel(false);
  }
}
