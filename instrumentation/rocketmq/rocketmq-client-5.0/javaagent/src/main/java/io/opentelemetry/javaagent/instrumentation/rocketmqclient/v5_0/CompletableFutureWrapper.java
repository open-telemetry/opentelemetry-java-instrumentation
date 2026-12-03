/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.rocketmqclient.v5_0;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import java.util.concurrent.CompletableFuture;

public class CompletableFutureWrapper {

  private CompletableFutureWrapper() {}

  public static <T> CompletableFuture<T> wrap(CompletableFuture<T> future) {
    CompletableFuture<T> result =
        new CompletableFuture<T>() {
          @Override
          public boolean cancel(boolean mayInterruptIfRunning) {
            if (isDone()) {
              return false;
            }
            // Let the SDK decide cancellation; its completion callback updates this future.
            return future.cancel(mayInterruptIfRunning) && isCancelled();
          }
        };
    Context context = Context.current();
    future.whenComplete((T value, Throwable throwable) -> {
      try (Scope ignored = context.makeCurrent()) {
        if (throwable != null) {
          result.completeExceptionally(throwable);
        } else {
          result.complete(value);
        }
      }
    });

    return result;
  }
}
