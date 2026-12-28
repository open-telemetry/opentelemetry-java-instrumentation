/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.redisson.v3_0;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import java.util.function.BiConsumer;
import javax.annotation.Nullable;
import org.redisson.api.RFuture;
import org.redisson.misc.RedissonPromise;

public class ContextPropagatingRFuture<T> extends RedissonPromise<T> {

  private final RFuture<T> delegate;
  @Nullable private volatile BiConsumer<T, Throwable> completion;

  private ContextPropagatingRFuture(RFuture<T> delegate, Context context) {
    this.delegate = delegate;
    completion =
        (result, error) -> {
          try (Scope ignored = context.makeCurrent()) {
            if (delegate.isCancelled()) {
              cancelFromDelegate();
            } else if (error != null) {
              tryFailure(error);
            } else {
              trySuccess(result);
            }
          }
          // Release the captured context only after the wrapper has published the outcome.
          completion = null;
        };
    delegate.whenComplete(completion);
  }

  public static <T> RFuture<T> wrap(RFuture<T> delegate, Context context) {
    if (context == Context.root() || delegate instanceof ContextPropagatingRFuture) {
      return delegate;
    }
    return new ContextPropagatingRFuture<>(delegate, context);
  }

  @SuppressWarnings("UnsynchronizedOverridesSynchronized")
  @Override
  public boolean cancel(boolean mayInterruptIfRunning) {
    if (!delegate.cancel(mayInterruptIfRunning)) {
      completeIfDelegateDone();
      return false;
    }
    cancelFromDelegate();
    return true;
  }

  private void completeIfDelegateDone() {
    // Redisson checks isSuccess() immediately after a failed cancellation. Its native promise
    // can be done before the CompletionStage is notified, so read the promise directly.
    BiConsumer<T, Throwable> completion = this.completion;
    if (completion == null || isDone() || !delegate.isDone()) {
      return;
    }
    if (delegate.isSuccess()) {
      completion.accept(delegate.getNow(), null);
    } else {
      // In Redisson 3.0, cause() throws for a cancelled promise.
      completion.accept(null, delegate.isCancelled() ? null : delegate.cause());
    }
  }

  private boolean cancelFromDelegate() {
    return super.cancel(false);
  }
}
