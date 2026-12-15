/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

// Includes work from:
/*
 * Copyright 2018 LINE Corporation
 *
 * LINE Corporation licenses this file to you under the Apache License,
 * version 2.0 (the "License"); you may not use this file except in compliance
 * with the License. You may obtain a copy of the License at:
 *
 *   https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations
 * under the License.
 */

package io.opentelemetry.javaagent.instrumentation.rxjava.v3_0;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.annotation.support.async.AsyncOperationEndStrategies;
import io.opentelemetry.instrumentation.rxjava.common.v3_0.RxJava3AsyncOperationEndStrategy;
import io.opentelemetry.instrumentation.rxjava.common.v3_0.TracingCompletableObserver;
import io.opentelemetry.instrumentation.rxjava.common.v3_0.TracingMaybeObserver;
import io.opentelemetry.instrumentation.rxjava.common.v3_0.TracingSingleObserver;
import io.reactivex.rxjava3.core.Maybe;
import io.reactivex.rxjava3.core.MaybeObserver;
import io.reactivex.rxjava3.functions.BiFunction;
import io.reactivex.rxjava3.functions.Function;
import io.reactivex.rxjava3.internal.fuseable.ConditionalSubscriber;
import io.reactivex.rxjava3.plugins.RxJavaPlugins;
import javax.annotation.Nullable;

// Adapted from Armeria for OpenTelemetry context propagation. Comparison source (Armeria 1.5.0):
// https://github.com/line/armeria/blob/armeria-1.5.0/rxjava3/src/main/java/com/linecorp/armeria/common/rxjava3/RequestContextAssembly.java

@SuppressWarnings("SuppressWarningsWithoutExplanation") // RxJavaPlugins uses raw types
final class TracingAssembly {

  // The agent's registry holds only a weak reference to this strategy.
  @Nullable private static RxJava3AsyncOperationEndStrategy asyncOperationEndStrategy;

  static void enable(boolean captureExperimentalSpanAttributes) {
    enableObservable();
    enableWrappedScheduleHandler();
    enableCompletable();
    enableSingle();
    enableMaybe();
    enableFlowable();
    enableParallel();
    enableWithSpanStrategy(captureExperimentalSpanAttributes);
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  private static void enableParallel() {
    RxJavaPlugins.setOnParallelAssembly(
        compose(
            RxJavaPlugins.getOnParallelAssembly(),
            parallelFlowable -> new TracingParallelFlowable(parallelFlowable, Context.current())));
  }

  private static void enableCompletable() {
    RxJavaPlugins.setOnCompletableSubscribe(
        biCompose(
            RxJavaPlugins.getOnCompletableSubscribe(),
            (completable, observer) -> {
              Context context = Context.current();
              try (Scope ignored = context.makeCurrent()) {
                return new TracingCompletableObserver(observer, context);
              }
            }));
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  private static void enableFlowable() {
    RxJavaPlugins.setOnFlowableSubscribe(
        biCompose(
            RxJavaPlugins.getOnFlowableSubscribe(),
            (flowable, subscriber) -> {
              Context context = Context.current();
              try (Scope ignored = context.makeCurrent()) {
                if (subscriber instanceof ConditionalSubscriber) {
                  return new TracingConditionalSubscriber<>(
                      (ConditionalSubscriber) subscriber, context);
                } else {
                  return new TracingSubscriber<>(subscriber, context);
                }
              }
            }));
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  private static void enableObservable() {
    RxJavaPlugins.setOnObservableSubscribe(
        biCompose(
            RxJavaPlugins.getOnObservableSubscribe(),
            (observable, observer) -> {
              Context context = Context.current();
              try (Scope ignored = context.makeCurrent()) {
                return new TracingObserver(observer, context);
              }
            }));
  }

  private static void enableWrappedScheduleHandler() {
    Function<? super Runnable, ? extends Runnable> oldScheduleHandler =
        RxJavaPlugins.getScheduleHandler();
    RxJavaPlugins.setScheduleHandler(runnable -> {
      Context context = Context.current();
      Runnable wrappedRunnable =
          () -> {
            try (Scope ignored = context.makeCurrent()) {
              runnable.run();
            }
          };
      // If there was a previous handler, apply it to our wrapped runnable
      return oldScheduleHandler != null
          ? oldScheduleHandler.apply(wrappedRunnable)
          : wrappedRunnable;
    });
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  private static void enableSingle() {
    RxJavaPlugins.setOnSingleSubscribe(
        biCompose(
            RxJavaPlugins.getOnSingleSubscribe(),
            (single, singleObserver) -> {
              Context context = Context.current();
              try (Scope ignored = context.makeCurrent()) {
                return new TracingSingleObserver(singleObserver, context);
              }
            }));
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  private static void enableMaybe() {
    RxJavaPlugins.setOnMaybeSubscribe(
        (BiFunction<? super Maybe, MaybeObserver, ? extends MaybeObserver>)
            biCompose(
                RxJavaPlugins.getOnMaybeSubscribe(),
                (BiFunction<Maybe, MaybeObserver, MaybeObserver>)
                    (maybe, maybeObserver) -> {
                      Context context = Context.current();
                      try (Scope ignored = context.makeCurrent()) {
                        return new TracingMaybeObserver(maybeObserver, context);
                      }
                    }));
  }

  private static void enableWithSpanStrategy(boolean captureExperimentalSpanAttributes) {
    asyncOperationEndStrategy =
        RxJava3AsyncOperationEndStrategy.builder()
            .setCaptureExperimentalSpanAttributes(captureExperimentalSpanAttributes)
            .build();
    AsyncOperationEndStrategies.instance().registerStrategy(asyncOperationEndStrategy);
  }

  private static <T> Function<? super T, ? extends T> compose(
      @Nullable Function<? super T, ? extends T> before, Function<? super T, ? extends T> after) {
    if (before == null) {
      return after;
    }
    return (T v) -> after.apply(before.apply(v));
  }

  private static <T, U> BiFunction<? super T, ? super U, ? extends U> biCompose(
      @Nullable BiFunction<? super T, ? super U, ? extends U> before,
      BiFunction<? super T, ? super U, ? extends U> after) {
    if (before == null) {
      return after;
    }
    return (T v, U u) -> after.apply(v, before.apply(v, u));
  }

  private TracingAssembly() {}
}
