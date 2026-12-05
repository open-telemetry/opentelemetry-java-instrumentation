/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.internal;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.BiConsumer;
import javax.annotation.Nullable;
import org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement;

/**
 * Publishes an operation's completion under its selected context while retaining the original
 * future as the cancellation target.
 *
 * <p>To request cancellation of the source, call {@code cancel} on the future returned by {@code
 * wrap}, not on a stage derived from it. A return value of {@code true} means the returned future
 * is cancelled. The completion hook may still be running on another thread.
 *
 * <p>Do not use this bridge if cancelling a stage derived from the source can cancel the underlying
 * operation. Stages derived from the returned future would lose that behavior.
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
   * Runs the hook once before the source completion handler publishes its outcome. Successful
   * caller cancellation can publish first if source observation is running or deferred. A hook
   * failure fails an otherwise successful result; a source failure or cancellation takes
   * precedence.
   */
  public static <T> CompletableFuture<T> wrap(
      CompletableFuture<T> source,
      Context callerContext,
      BiConsumer<? super T, ? super Throwable> completionHook) {
    return wrapWithContext(
        source,
        callerContext,
        (value, error) -> {
          completionHook.accept(value, error);
          return callerContext;
        });
  }

  /**
   * Like {@link #wrap(CompletableFuture, Context, BiConsumer)}, but the hook selects the context
   * for this completion. A null context leaves the completing thread's context unchanged. The
   * cancellation context is used if caller cancellation publishes before source observation.
   */
  public static <T> CompletableFuture<T> wrapWithContext(
      CompletableFuture<T> source,
      @Nullable Context cancellationContext,
      CompletionContext<? super T> completionHook) {
    CompletableFuture<T> result = new CancellationForwardingFuture<>(source, cancellationContext);
    source.whenComplete((value, error) -> {
      Throwable failure = error;
      Context context = cancellationContext;
      try {
        context = completionHook.apply(value, error);
      } catch (Throwable t) {
        if (failure == null) {
          failure = t instanceof CompletionException ? t : new CompletionException(t);
        }
      }
      try (Scope ignored = context == null ? null : context.makeCurrent()) {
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

  /**
   * Selects the publication context after observing the source outcome.
   *
   * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
   * at any time.
   */
  @FunctionalInterface
  public interface CompletionContext<T> {
    @Nullable
    Context apply(@Nullable T value, @Nullable Throwable error);
  }

  @IgnoreJRERequirement
  private static final class CancellationForwardingFuture<T> extends CompletableFuture<T> {
    @Nullable private volatile CancellationState<T> cancellationState;

    private CancellationForwardingFuture(
        CompletableFuture<T> source, @Nullable Context callerContext) {
      cancellationState = new CancellationState<>(source, callerContext);
      whenComplete((value, error) -> cancellationState = null);
    }

    @Override
    public boolean cancel(boolean mayInterruptIfRunning) {
      CancellationState<T> state = cancellationState;
      if (state == null || isDone()) {
        return isCancelled();
      }
      if (!state.source.cancel(mayInterruptIfRunning)) {
        return false;
      }
      try (Scope ignored = state.callerContext == null ? null : state.callerContext.makeCurrent()) {
        return super.cancel(mayInterruptIfRunning);
      }
    }
  }

  @IgnoreJRERequirement
  private static final class CancellationState<T> {
    private final CompletableFuture<T> source;
    @Nullable private final Context callerContext;

    private CancellationState(CompletableFuture<T> source, @Nullable Context callerContext) {
      this.source = source;
      this.callerContext = callerContext;
    }
  }
}
