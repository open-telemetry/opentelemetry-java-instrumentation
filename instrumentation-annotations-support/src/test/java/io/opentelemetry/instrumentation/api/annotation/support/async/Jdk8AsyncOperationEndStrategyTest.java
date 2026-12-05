/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.annotation.support.async;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.BiConsumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class Jdk8AsyncOperationEndStrategyTest {
  @Mock Instrumenter<String, String> instrumenter;

  final AsyncOperationEndStrategy underTest = Jdk8AsyncOperationEndStrategy.INSTANCE;

  @Test
  void shouldEndOperationOnAlreadyCompletedFuture() {
    // given
    Context context = Context.root();

    // when
    CompletableFuture<String> future = CompletableFuture.completedFuture("done!");
    assertThat(underTest.end(instrumenter, context, "request", future, String.class))
        .isSameAs(future);

    // then
    verify(instrumenter).end(context, "request", "done!", null);
  }

  @Test
  void shouldEndOperationOnAlreadyFailedFuture() {
    // given
    Context context = Context.root();

    CompletableFuture<String> future = new CompletableFuture<>();
    Exception exception = new CompletionException(new RuntimeException("boom!"));
    future.completeExceptionally(exception);

    // when
    assertThat(underTest.end(instrumenter, context, "request", future, String.class))
        .isSameAs(future);

    // then
    verify(instrumenter).end(context, "request", null, exception);
  }

  @Test
  void shouldNotPassResponseIfItHasDifferentTypeThanExpected() {
    // given
    Context context = Context.root();

    // when
    underTest.end(
        instrumenter, context, "request", CompletableFuture.completedFuture(42), String.class);

    // then
    verify(instrumenter).end(context, "request", null, null);
  }

  @Test
  void shouldEndOperationWhenFutureCompletes() {
    // given
    Context context = Context.root();

    CompletableFuture<String> future = new CompletableFuture<>();

    // when
    assertThat(underTest.end(instrumenter, context, "request", future, String.class))
        .isSameAs(future);

    // then
    verifyNoInteractions(instrumenter);

    // when
    future.complete("done!");

    // then
    verify(instrumenter).end(context, "request", "done!", null);
  }

  @Test
  void shouldEndOperationWhenFutureFails() {
    // given
    Context context = Context.root();

    CompletableFuture<String> future = new CompletableFuture<>();

    // when
    assertThat(underTest.end(instrumenter, context, "request", future, String.class))
        .isSameAs(future);

    // then
    verifyNoInteractions(instrumenter);

    // when
    Exception exception = new CompletionException(new RuntimeException("boom!"));
    future.completeExceptionally(exception);

    // then
    verify(instrumenter).end(context, "request", null, exception);
  }

  @Test
  void shouldReturnOriginalFutureAndEndOperationOnCancellation() {
    Context context = Context.root();
    CompletableFuture<String> future = new CompletableFuture<>();

    Object result = underTest.end(instrumenter, context, "request", future, String.class);
    assertThat(result).isSameAs(future);
    verifyNoInteractions(instrumenter);

    assertThat(((CompletableFuture<?>) result).cancel(true)).isTrue();
    assertThat(future).isCancelled();
    verify(instrumenter)
        .end(same(context), eq("request"), isNull(), any(CancellationException.class));
    future.cancel(false);
    verifyNoMoreInteractions(instrumenter);
  }

  @Test
  void shouldEndOperationOnAlreadyCancelledFuture() {
    Context context = Context.root();
    CompletableFuture<String> future = new CompletableFuture<>();
    future.cancel(false);

    assertThat(underTest.end(instrumenter, context, "request", future, String.class))
        .isSameAs(future);
    verify(instrumenter)
        .end(same(context), eq("request"), isNull(), any(CancellationException.class));
  }

  @Test
  @SuppressWarnings("unchecked")
  void shouldObserveOriginalCompletionStage() {
    Context context = Context.root();
    CompletableFuture<String> future = new CompletableFuture<>();
    CompletionStage<String> stage = mock(CompletionStage.class);
    doAnswer(
            invocation -> {
              BiConsumer<? super String, ? super Throwable> observer = invocation.getArgument(0);
              return future.whenComplete(observer);
            })
        .when(stage)
        .whenComplete(any());

    assertThat(underTest.end(instrumenter, context, "request", stage, String.class))
        .isSameAs(stage);
    verifyNoInteractions(instrumenter);

    future.complete("done!");
    verify(instrumenter).end(context, "request", "done!", null);
    verifyNoMoreInteractions(instrumenter);
  }
}
