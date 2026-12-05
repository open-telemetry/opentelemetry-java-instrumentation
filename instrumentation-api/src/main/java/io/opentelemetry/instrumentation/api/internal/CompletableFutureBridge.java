/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.internal;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement;

/**
 * Publishes an operation's completion under its captured caller context while retaining the
 * original future as the cancellation target.
 *
 * <p>Cancelling dependent stages does not cancel the source. Cancellation returns true only if the
 * returned future is cancelled; it does not wait for a completion hook already running elsewhere.
 *
 * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
 * at any time.
 */
// CompletableFuture is available in Java 8, but not on older Android runtimes.
@IgnoreJRERequirement
public final class CompletableFutureBridge {

  public static <T> CompletableFuture<T> wrap(CompletableFuture<T> source, Context callerContext) {
    return wrap(source, callerContext, (value, error) -> {});
  }

  /**
   * Runs the hook once, before publishing the source outcome. A hook failure fails an otherwise
   * successful result; a source failure or cancellation takes precedence over a hook failure.
   */
  public static <T> CompletableFuture<T> wrap(
      CompletableFuture<T> source,
      Context callerContext,
      BiConsumer<? super T, ? super Throwable> completionHook) {
    CompletableFuture<T> result = new CancellationForwardingFuture<>(source);
    source.whenComplete((value, error) -> {
      Throwable failure = error;
      try {
        completionHook.accept(value, error);
      } catch (Throwable t) {
        if (failure == null) {
          failure = t;
        }
      }
      try (Scope ignored = callerContext.makeCurrent()) {
        if (failure == null) {
          result.complete(value);
        } else {
          result.completeExceptionally(failure);
        }
      }
    });
    return result;
  }

  private CompletableFutureBridge() {}

  @IgnoreJRERequirement
  private static final class CancellationForwardingFuture<T> extends CompletableFuture<T> {
    private final CompletableFuture<T> source;

    private CancellationForwardingFuture(CompletableFuture<T> source) {
      this.source = source;
    }

    @Override
    public boolean cancel(boolean mayInterruptIfRunning) {
      if (isDone()) {
        return isCancelled();
      }
      // Only source completion publishes an outcome, so cancellation cannot bypass the hook.
      return source.cancel(mayInterruptIfRunning) && isCancelled();
    }
  }
}
