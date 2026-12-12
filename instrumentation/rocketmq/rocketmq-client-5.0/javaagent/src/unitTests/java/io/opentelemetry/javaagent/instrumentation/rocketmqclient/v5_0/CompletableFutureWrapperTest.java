/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.rocketmqclient.v5_0;

import static net.javacrumbs.futureconverter.java8guava.FutureConverter.toCompletableFuture;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.apache.rocketmq.shaded.com.google.common.util.concurrent.AbstractFuture;
import org.apache.rocketmq.shaded.com.google.common.util.concurrent.MoreExecutors;
import org.apache.rocketmq.shaded.com.google.common.util.concurrent.SettableFuture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CompletableFutureWrapperTest {

  private static final ContextKey<String> KEY = ContextKey.named("test-context");

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  @SuppressWarnings("Interruption")
  void propagatesCancellation(boolean mayInterruptIfRunning) {
    CancellationTrackingFuture source = new CancellationTrackingFuture();
    CompletableFuture<String> sdk = toCompletableFuture(source);

    CompletableFuture<String> returned =
        completeWithContext(
            sdk, future -> assertThat(future.cancel(mayInterruptIfRunning)).isTrue());

    assertThat(returned).isCancelled();
    assertThat(sdk).isCancelled();
    assertThat(source.isCancelled()).isTrue();
    assertThat(source.interrupted()).isEqualTo(mayInterruptIfRunning);
    assertThat(returned.cancel(mayInterruptIfRunning)).isFalse();
  }

  @Test
  void preservesSuccessfulCompletion() {
    CompletableFuture<String> sdk = new CompletableFuture<>();
    CompletableFuture<String> returned =
        completeWithContext(sdk, ignored -> sdk.complete("receipt"));

    assertThat(returned).isCompletedWithValue("receipt");
    assertThat(returned.cancel(false)).isFalse();
  }

  @Test
  void preservesFailedCompletion() {
    CompletableFuture<String> sdk = new CompletableFuture<>();
    IllegalStateException failure = new IllegalStateException("send failed");
    CompletableFuture<String> returned =
        completeWithContext(sdk, ignored -> sdk.completeExceptionally(failure));

    assertThat(returned).isCompletedExceptionally();
    assertThat(returned.handle((value, error) -> error).join()).isSameAs(failure);
    assertThat(returned.cancel(false)).isFalse();
  }

  @Test
  void preservesSdkCancellation() {
    CompletableFuture<String> sdk = new CompletableFuture<>();
    CompletableFuture<String> returned = completeWithContext(sdk, ignored -> sdk.cancel(false));

    assertThat(returned).isCancelled();
    assertThat(returned.cancel(false)).isFalse();
  }

  @Test
  void rejectsCancellationAfterSdkHasCompleted() {
    DelayedCompletionFuture<String> sdk = new DelayedCompletionFuture<>();
    CompletableFuture<String> returned = CompletableFutureWrapper.wrap(sdk);

    assertThat(sdk.complete("receipt")).isTrue();
    assertThat(returned).isNotDone();

    assertThat(returned.cancel(false)).isFalse();
    assertThat(sdk).isCompletedWithValue("receipt");
    assertThat(returned).isNotDone();

    sdk.runCompletion();
    assertThat(returned).isCompletedWithValue("receipt");
  }

  @Test
  void cancelsBeforeSdkCompletionCallbackRuns() {
    DelayedCompletionFuture<String> sdk = new DelayedCompletionFuture<>();
    CompletableFuture<String> returned =
        completeWithContext(sdk, future -> assertThat(future.cancel(false)).isTrue());

    assertThat(sdk).isCancelled();
    assertThat(returned).isCancelled();

    sdk.runCompletion();
    assertThat(returned).isCancelled();
  }

  @Test
  void preservesSdkCancelledStateWhenCancellationReturnsFalse() {
    SettableFuture<String> source = SettableFuture.create();
    CompletableFuture<Void> beforeConversion = new CompletableFuture<>();

    // Attempt cancellation after Guava completes, before the SDK converter is notified.
    source.addListener(() -> beforeConversion.complete(null), MoreExecutors.directExecutor());

    CompletableFuture<String> sdk = toCompletableFuture(source);
    CompletableFuture<String> returned = CompletableFutureWrapper.wrap(sdk);
    CompletableFuture<Boolean> cancellation =
        beforeConversion.thenApply(ignored -> {
          assertThat(source.isDone()).isTrue();
          assertThat(sdk).isNotDone();
          assertThat(returned).isNotDone();
          return returned.cancel(false);
        });

    assertThat(source.set("receipt")).isTrue();

    assertThat(cancellation).isCompletedWithValue(false);
    assertThat(sdk).isCancelled();
    assertThat(returned).isCancelled();
  }

  @Test
  void doesNotCancelSdkAfterCallerCompletesReturnedFuture() {
    CompletableFuture<String> sdk = new CompletableFuture<>();
    CompletableFuture<String> returned = CompletableFutureWrapper.wrap(sdk);

    assertThat(returned.complete("caller-result")).isTrue();
    assertThat(returned.cancel(false)).isFalse();
    assertThat(sdk).isNotDone();

    assertThat(sdk.complete("receipt")).isTrue();
    assertThat(returned).isCompletedWithValue("caller-result");
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void rejectsCancellationWhenCallerCompletesDuringCancellation(boolean exceptionally) {
    SettableFuture<String> source = SettableFuture.create();
    CompletableFuture<Void> beforeConversion = new CompletableFuture<>();

    // Complete the returned future during cancellation, before the converter is notified.
    source.addListener(() -> beforeConversion.complete(null), MoreExecutors.directExecutor());

    CompletableFuture<String> sdk = toCompletableFuture(source);
    CompletableFuture<String> returned = CompletableFutureWrapper.wrap(sdk);
    IllegalStateException failure = new IllegalStateException("caller failure");
    CompletableFuture<Boolean> completion =
        beforeConversion.thenApply(ignored -> {
          assertThat(sdk).isNotDone();
          return exceptionally
              ? returned.completeExceptionally(failure)
              : returned.complete("caller-result");
        });

    assertThat(returned.cancel(false)).isFalse();
    assertThat(completion).isCompletedWithValue(true);
    assertThat(source.isCancelled()).isTrue();
    assertThat(sdk).isCancelled();
    assertThat(returned.isCancelled()).isFalse();
    if (exceptionally) {
      assertThat(returned.handle((value, error) -> error).join()).isSameAs(failure);
    } else {
      assertThat(returned).isCompletedWithValue("caller-result");
    }
  }

  @Test
  void cancellingDependentStageDoesNotCancelSend() {
    CompletableFuture<String> sdk = new CompletableFuture<>();
    CompletableFuture<String> returned = CompletableFutureWrapper.wrap(sdk);
    CompletableFuture<Integer> dependent = returned.thenApply(String::length);

    assertThat(dependent.cancel(false)).isTrue();
    assertThat(returned).isNotDone();
    assertThat(sdk).isNotDone();

    assertThat(sdk.complete("receipt")).isTrue();
    assertThat(returned).isCompletedWithValue("receipt");
  }

  private static CompletableFuture<String> completeWithContext(
      CompletableFuture<String> sdk, Consumer<CompletableFuture<String>> completion) {
    Context caller = Context.root().with(KEY, "caller");
    CompletableFuture<String> returned;
    try (Scope ignored = caller.makeCurrent()) {
      returned = CompletableFutureWrapper.wrap(sdk);
    }
    CompletableFuture<Context> observed = returned.handle((value, error) -> Context.current());

    Context completing = Context.root().with(KEY, "completing");
    try (Scope ignored = completing.makeCurrent()) {
      completion.accept(returned);
      assertThat(Context.current()).isSameAs(completing);
    }

    assertThat(observed).isDone();
    assertThat(observed.join()).isSameAs(caller);
    return returned;
  }

  private static final class CancellationTrackingFuture extends AbstractFuture<String> {
    boolean interrupted() {
      return wasInterrupted();
    }
  }

  // Adapted from LettuceAttributesGetterTest.DelayedCompletionFuture.
  private static final class DelayedCompletionFuture<T> extends CompletableFuture<T> {
    private Runnable completion;

    @Override
    public CompletableFuture<T> whenComplete(BiConsumer<? super T, ? super Throwable> action) {
      return super.whenCompleteAsync(action, task -> completion = task);
    }

    void runCompletion() {
      completion.run();
    }
  }
}
