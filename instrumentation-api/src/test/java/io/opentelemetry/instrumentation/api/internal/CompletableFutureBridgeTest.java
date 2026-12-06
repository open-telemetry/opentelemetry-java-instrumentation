/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.internal;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CompletableFutureBridgeTest {

  @Test
  void wrapWithoutHook() {
    Context caller = Context.root().with(ContextKey.named("test"), "caller");
    Context completingThread = Context.root().with(ContextKey.named("test"), "completing-thread");
    CompletableFuture<String> source = new CompletableFuture<>();
    CompletableFuture<String> result = CompletableFutureBridge.wrap(source, caller);
    AtomicReference<Context> seen = new AtomicReference<>();
    result.thenAccept(value -> seen.set(Context.current()));

    try (Scope ignored = completingThread.makeCurrent()) {
      source.complete("value");
      assertThat(seen.get()).isSameAs(caller);
      assertThat(Context.current()).isSameAs(completingThread);
    }
    assertThat(result.join()).isEqualTo("value");

    RecordingFuture<String> cancellationSource = new RecordingFuture<>(true);
    CompletableFuture<String> cancellationResult =
        CompletableFutureBridge.wrap(cancellationSource, caller);
    assertThat(cancellationResult.cancel(true)).isTrue();
    assertThat(cancellationSource.isCancelled()).isTrue();
    assertThat(cancellationSource.interrupt).isTrue();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void success(boolean alreadyComplete) {
    CompletableFuture<String> source = new CompletableFuture<>();
    if (alreadyComplete) {
      source.complete("value");
    }
    AtomicInteger observations = new AtomicInteger();
    CompletableFuture<String> result =
        CompletableFutureBridge.wrap(
            source,
            Context.root(),
            (value, error) -> {
              assertThat(value).isEqualTo("value");
              assertThat(error).isNull();
              observations.incrementAndGet();
            });
    CompletableFuture<Void> callback =
        result.thenAccept(value -> assertThat(observations.get()).isEqualTo(1));

    source.complete("value");

    assertThat(result.join()).isEqualTo("value");
    callback.join();
    assertThat(observations.get()).isEqualTo(1);
    assertThat(result.cancel(true)).isFalse();
    assertThat(source.isCancelled()).isFalse();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void failure(boolean alreadyComplete) {
    CompletableFuture<String> source = new CompletableFuture<>();
    IllegalStateException failure = new IllegalStateException("source");
    if (alreadyComplete) {
      source.completeExceptionally(failure);
    }
    CompletableFuture<String> result =
        CompletableFutureBridge.wrap(source, Context.root(), (value, error) -> {});
    source.completeExceptionally(failure);

    assertThatThrownBy(result::join)
        .isInstanceOf(CompletionException.class)
        .cause()
        .isSameAs(failure);
    assertThat(result.cancel(false)).isFalse();
  }

  @Test
  void nullSuccess() {
    CompletableFuture<String> source = new CompletableFuture<>();
    CompletableFuture<String> result =
        CompletableFutureBridge.wrap(source, Context.root(), (value, error) -> {});

    source.complete(null);

    assertThat(result.join()).isNull();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void acceptedCancellation(boolean interrupt) {
    RecordingFuture<String> source = new RecordingFuture<>(true);
    AtomicInteger observations = new AtomicInteger();
    CompletableFuture<String> result =
        CompletableFutureBridge.wrap(
            source,
            Context.root(),
            (value, error) -> {
              assertThat(error).isInstanceOf(CancellationException.class);
              observations.incrementAndGet();
            });
    CompletableFuture<Integer> callback = result.handle((value, error) -> observations.get());

    assertThat(result.cancel(interrupt)).isTrue();
    assertThat(callback.join()).isEqualTo(1);
    assertThat(source.interrupt).isEqualTo(interrupt);
    assertThat(source.isCancelled()).isTrue();
    assertThat(result.isCancelled()).isTrue();
    assertThatThrownBy(result::join).isInstanceOf(CancellationException.class);
    assertThat(result.cancel(!interrupt)).isTrue();
    assertThat(source.cancellations).isEqualTo(1);
    assertThat(observations.get()).isEqualTo(1);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void rejectedCancellation(boolean interrupt) {
    RecordingFuture<String> source = new RecordingFuture<>(false);
    CompletableFuture<String> result =
        CompletableFutureBridge.wrap(source, Context.root(), (value, error) -> {});

    assertThat(result.cancel(interrupt)).isFalse();
    assertThat(source.interrupt).isEqualTo(interrupt);
    assertThat(result.isDone()).isFalse();
    source.complete("value");
    assertThat(result.join()).isEqualTo("value");
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void acceptedCancellationWithDeferredNotification(boolean interrupt) {
    CompletableFuture<String> notification = new CompletableFuture<>();
    RecordingFuture<String> source =
        new RecordingFuture<String>(true) {
          @Override
          public CompletableFuture<String> whenComplete(
              BiConsumer<? super String, ? super Throwable> action) {
            return notification.whenComplete(action);
          }
        };
    ContextKey<String> key = ContextKey.named("test");
    Context caller = Context.root().with(key, "caller");
    Context cancellingThread = Context.root().with(key, "cancelling-thread");
    AtomicInteger observations = new AtomicInteger();
    CompletableFuture<String> result =
        CompletableFutureBridge.wrap(
            source, caller, (value, error) -> observations.incrementAndGet());
    AtomicReference<Context> seen = new AtomicReference<>();
    CompletableFuture<String> callback =
        result.whenComplete((value, error) -> seen.set(Context.current()));

    try (Scope ignored = cancellingThread.makeCurrent()) {
      assertThat(result.cancel(interrupt)).isTrue();
      assertThat(result.isCancelled()).isTrue();
      assertThat(callback.isDone()).isTrue();
      assertThat(seen.get()).isSameAs(caller);
      assertThat(Context.current()).isSameAs(cancellingThread);
    }
    assertThat(source.interrupt).isEqualTo(interrupt);
    assertThat(source.isCancelled()).isTrue();
    assertThat(observations.get()).isZero();
    notification.cancel(false);
    assertThat(observations.get()).isEqualTo(1);
    assertThat(result.isCancelled()).isTrue();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void sourceCancellation(boolean alreadyCancelled) {
    CompletableFuture<String> source = new CompletableFuture<>();
    if (alreadyCancelled) {
      source.cancel(false);
    }
    CompletableFuture<String> result =
        CompletableFutureBridge.wrap(source, Context.root(), (value, error) -> {});

    source.cancel(false);

    assertThat(result.isCancelled()).isTrue();
  }

  @Test
  void dependentCancellationIsIndependent() {
    RecordingFuture<String> source = new RecordingFuture<>(true);
    CompletableFuture<String> result =
        CompletableFutureBridge.wrap(source, Context.root(), (value, error) -> {});
    CompletableFuture<Integer> dependent = result.thenApply(String::length);
    CompletableFuture<String> sibling = result.thenApply(value -> value + "!");

    assertThat(dependent.cancel(true)).isTrue();
    assertThat(source.cancellations).isZero();
    assertThat(result.isDone()).isFalse();
    source.complete("value");

    assertThat(result.join()).isEqualTo("value");
    assertThat(sibling.join()).isEqualTo("value!");
    assertThat(dependent.isCancelled()).isTrue();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void completedReturnedFutureDoesNotCancelSource(boolean exceptional) {
    RecordingFuture<String> source = new RecordingFuture<>(true);
    CompletableFuture<String> result =
        CompletableFutureBridge.wrap(source, Context.root(), (value, error) -> {});
    IllegalStateException failure = new IllegalStateException("caller");

    if (exceptional) {
      result.completeExceptionally(failure);
    } else {
      result.complete("caller");
    }
    assertThat(result.cancel(true)).isFalse();
    assertThat(source.cancellations).isZero();
    source.complete("source");
    if (exceptional) {
      assertThatThrownBy(result::join).cause().isSameAs(failure);
    } else {
      assertThat(result.join()).isEqualTo("caller");
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "source-success",
        "source-failure",
        "source-cancellation",
        "caller-success",
        "caller-failure",
        "caller-cancellation",
        "caller-exceptional-cancellation",
        "caller-obtrusion",
        "caller-exceptional-obtrusion"
      })
  void releasesCancellationStateOnCompletion(String outcome) {
    CompletableFuture<String> source = new CompletableFuture<>();
    AtomicInteger observations = new AtomicInteger();
    CompletableFuture<String> result =
        CompletableFutureBridge.wrap(
            source,
            Context.root().with(ContextKey.named("test"), "caller"),
            (value, error) -> observations.incrementAndGet());

    assertThat((Object) result).extracting("cancellationState").isNotNull();
    switch (outcome) {
      case "source-success":
        source.complete("source");
        break;
      case "source-failure":
        source.completeExceptionally(new IllegalStateException("source"));
        break;
      case "source-cancellation":
        source.cancel(false);
        break;
      case "caller-success":
        result.complete("caller");
        break;
      case "caller-failure":
        result.completeExceptionally(new IllegalStateException("caller"));
        break;
      case "caller-cancellation":
        result.cancel(false);
        break;
      case "caller-exceptional-cancellation":
        result.completeExceptionally(new CancellationException("caller"));
        break;
      case "caller-obtrusion":
        result.obtrudeValue("caller");
        break;
      case "caller-exceptional-obtrusion":
        result.obtrudeException(new IllegalStateException("caller"));
        break;
      default:
        throw new AssertionError(outcome);
    }

    assertThat((Object) result).extracting("cancellationState").isNull();
    source.complete("late");
    assertThat(observations.get()).isEqualTo(1);
  }

  @Test
  void cancellationSnapshotSurvivesConcurrentCallerCompletion() throws Exception {
    CountDownLatch cancelling = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    CompletableFuture<String> source =
        new CompletableFuture<String>() {
          @Override
          public boolean cancel(boolean mayInterruptIfRunning) {
            cancelling.countDown();
            try {
              assertThat(release.await(10, SECONDS)).isTrue();
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
              throw new AssertionError(e);
            }
            return super.cancel(mayInterruptIfRunning);
          }
        };
    Context caller = Context.root().with(ContextKey.named("test"), "caller");
    CompletableFuture<String> result =
        CompletableFutureBridge.wrap(source, caller, (value, error) -> {});
    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      Future<Boolean> cancellation = executor.submit(() -> result.cancel(true));
      assertThat(cancelling.await(10, SECONDS)).isTrue();
      assertThat(result.complete("caller")).isTrue();
      assertThat((Object) result).extracting("cancellationState").isNull();
      release.countDown();

      assertThat(cancellation.get(10, SECONDS)).isFalse();
      assertThat(result.join()).isEqualTo("caller");
      assertThat(source.isCancelled()).isTrue();
    } finally {
      release.countDown();
      executor.shutdownNow();
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void completionWinsDuringCancellation(boolean exceptional) {
    IllegalStateException failure = new IllegalStateException("source");
    CompletableFuture<String> source =
        new CompletableFuture<String>() {
          @Override
          public boolean cancel(boolean mayInterruptIfRunning) {
            if (exceptional) {
              completeExceptionally(failure);
            } else {
              complete("value");
            }
            return super.cancel(mayInterruptIfRunning);
          }
        };
    CompletableFuture<String> result =
        CompletableFutureBridge.wrap(source, Context.root(), (value, error) -> {});

    assertThat(result.cancel(true)).isFalse();
    if (exceptional) {
      assertThatThrownBy(result::join).cause().isSameAs(failure);
    } else {
      assertThat(result.join()).isEqualTo("value");
    }
    assertThat(result.isCancelled()).isFalse();
  }

  @Test
  void cancellationWinsOverLateCompletion() {
    CompletableFuture<String> source = new CompletableFuture<>();
    CompletableFuture<String> result =
        CompletableFutureBridge.wrap(source, Context.root(), (value, error) -> {});

    assertThat(result.cancel(false)).isTrue();
    assertThat(source.complete("late")).isFalse();
    assertThat(source.completeExceptionally(new IllegalStateException("late"))).isFalse();
    assertThat(result.isCancelled()).isTrue();
  }

  @Test
  void returnedCompletionWinsDuringCancellation() {
    AtomicReference<CompletableFuture<String>> returned = new AtomicReference<>();
    CompletableFuture<String> source =
        new CompletableFuture<String>() {
          @Override
          public boolean cancel(boolean mayInterruptIfRunning) {
            returned.get().complete("caller");
            return super.cancel(mayInterruptIfRunning);
          }
        };
    CompletableFuture<String> result =
        CompletableFutureBridge.wrap(source, Context.root(), (value, error) -> {});
    returned.set(result);

    assertThat(result.cancel(true)).isFalse();
    assertThat(result.join()).isEqualTo("caller");
    assertThat(source.isCancelled()).isTrue();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void cancellationDuringObservation(boolean cancellation) throws Exception {
    CompletableFuture<String> source = new CompletableFuture<>();
    CountDownLatch observing = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    CompletableFuture<String> result =
        CompletableFutureBridge.wrap(
            source,
            Context.root(),
            (value, error) -> {
              observing.countDown();
              try {
                assertThat(release.await(10, SECONDS)).isTrue();
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
              }
            });
    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      Future<?> completion =
          executor.submit(() -> {
            if (cancellation) {
              source.cancel(false);
            } else {
              source.complete("value");
            }
          });
      assertThat(observing.await(10, SECONDS)).isTrue();
      assertThat(result.cancel(true)).isEqualTo(cancellation);
      assertThat(result.isDone()).isEqualTo(cancellation);
      release.countDown();
      completion.get(10, SECONDS);
      if (cancellation) {
        assertThat(result.isCancelled()).isTrue();
      } else {
        assertThat(result.join()).isEqualTo("value");
      }
    } finally {
      release.countDown();
      executor.shutdownNow();
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"success", "failure", "cancellation"})
  void inlineCallbackContextAndRestoration(String outcome) {
    ContextKey<String> key = ContextKey.named("test");
    Context caller = Context.root().with(key, "caller");
    Context callbackThread = Context.root().with(key, "callback-thread");
    CompletableFuture<String> source = new CompletableFuture<>();
    CompletableFuture<String> result =
        CompletableFutureBridge.wrap(source, caller, (value, error) -> {});
    AtomicReference<Context> seen = new AtomicReference<>();
    CompletableFuture<String> callback =
        result.whenComplete((value, error) -> seen.set(Context.current()));

    try (Scope ignored = callbackThread.makeCurrent()) {
      switch (outcome) {
        case "success":
          source.complete("value");
          break;
        case "failure":
          source.completeExceptionally(new IllegalStateException("source"));
          break;
        case "cancellation":
          result.cancel(true);
          break;
        default:
          throw new AssertionError(outcome);
      }
      assertThat(seen.get()).isSameAs(caller);
      assertThat(Context.current()).isSameAs(callbackThread);
      assertThat(callback.isDone()).isTrue();
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"success", "failure", "cancellation"})
  void throwingHookDoesNotStrandResultAndSourceErrorWins(String outcome) {
    CompletableFuture<String> source = new CompletableFuture<>();
    IllegalStateException sourceFailure = new IllegalStateException("source");
    IllegalArgumentException hookFailure = new IllegalArgumentException("hook");
    CompletableFuture<String> result =
        CompletableFutureBridge.wrap(
            source,
            Context.root(),
            (value, error) -> {
              throw hookFailure;
            });

    switch (outcome) {
      case "success":
        source.complete("value");
        assertThatThrownBy(result::join).cause().isSameAs(hookFailure);
        break;
      case "failure":
        source.completeExceptionally(sourceFailure);
        assertThatThrownBy(result::join).cause().isSameAs(sourceFailure);
        break;
      case "cancellation":
        assertThat(result.cancel(true)).isTrue();
        assertThat(result.isCancelled()).isTrue();
        break;
      default:
        throw new AssertionError(outcome);
    }
  }

  @Test
  void completionSelectsContextWithoutChangingHookContext() {
    ContextKey<String> key = ContextKey.named("test");
    Context selected = Context.root().with(key, "selected");
    Context completingThread = Context.root().with(key, "completing-thread");
    CompletableFuture<String> source = new CompletableFuture<>();
    CompletableFuture<String> result =
        CompletableFutureBridge.wrapWithContext(
            source,
            null,
            (value, error) -> {
              assertThat(Context.current()).isSameAs(completingThread);
              return selected;
            });
    AtomicReference<Context> seen = new AtomicReference<>();
    result.thenAccept(value -> seen.set(Context.current()));

    try (Scope ignored = completingThread.makeCurrent()) {
      source.complete("value");
      assertThat(seen.get()).isSameAs(selected);
      assertThat(Context.current()).isSameAs(completingThread);
    }
    assertThat(result.join()).isEqualTo("value");
  }

  @ParameterizedTest
  @ValueSource(strings = {"success", "failure", "cancellation"})
  void nullableCompletionContextLeavesThreadContextUnchanged(String outcome) {
    Context threadContext = Context.root().with(ContextKey.named("test"), "thread");
    CompletableFuture<String> source = new CompletableFuture<>();
    CompletableFuture<String> result =
        CompletableFutureBridge.wrapWithContext(source, null, (value, error) -> null);
    AtomicReference<Context> seen = new AtomicReference<>();
    result.whenComplete((value, error) -> seen.set(Context.current()));

    try (Scope ignored = threadContext.makeCurrent()) {
      switch (outcome) {
        case "success":
          source.complete("value");
          break;
        case "failure":
          source.completeExceptionally(new IllegalStateException("source"));
          break;
        case "cancellation":
          assertThat(result.cancel(false)).isTrue();
          assertThat(source.isCancelled()).isTrue();
          break;
        default:
          throw new AssertionError(outcome);
      }
      assertThat(seen.get()).isSameAs(threadContext);
      assertThat(Context.current()).isSameAs(threadContext);
    }
  }

  @Test
  void hookCancellationIsNotSourceCancellation() {
    CompletableFuture<String> source = new CompletableFuture<>();
    CancellationException hookFailure = new CancellationException("hook");
    CompletableFuture<String> result =
        CompletableFutureBridge.wrap(
            source,
            Context.root(),
            (value, error) -> {
              throw hookFailure;
            });

    source.complete("value");

    assertThat(result.isCancelled()).isFalse();
    assertThatThrownBy(result::join)
        .isInstanceOf(CompletionException.class)
        .cause()
        .isSameAs(hookFailure);
  }

  @Test
  void hookCompletionExceptionIsNotWrappedAgain() {
    CompletableFuture<String> source = new CompletableFuture<>();
    CompletionException hookFailure = new CompletionException(new IllegalArgumentException("hook"));
    CompletableFuture<String> result =
        CompletableFutureBridge.wrap(
            source,
            Context.root(),
            (value, error) -> {
              throw hookFailure;
            });

    source.complete("value");

    assertThatThrownBy(result::join).isSameAs(hookFailure);
  }

  private static class RecordingFuture<T> extends CompletableFuture<T> {
    private final boolean acceptsCancellation;
    private int cancellations;
    private boolean interrupt;

    private RecordingFuture(boolean acceptsCancellation) {
      this.acceptsCancellation = acceptsCancellation;
    }

    @Override
    public boolean cancel(boolean mayInterruptIfRunning) {
      cancellations++;
      interrupt = mayInterruptIfRunning;
      return acceptsCancellation && super.cancel(mayInterruptIfRunning);
    }
  }
}
