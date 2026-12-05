/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.pulsar.v2_8.telemetry;

import static io.opentelemetry.javaagent.instrumentation.pulsar.v2_8.telemetry.PulsarSingletons.listenerProcessingScope;
import static java.util.Collections.singletonList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.internal.ScopedThreadSuppression;
import io.opentelemetry.instrumentation.api.internal.SpanKey;
import io.opentelemetry.instrumentation.api.internal.Timer;
import io.opentelemetry.javaagent.instrumentation.pulsar.v2_8.VirtualFieldStore;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.pulsar.client.api.Consumer;
import org.apache.pulsar.client.api.Message;
import org.apache.pulsar.client.api.Messages;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PulsarSingletonsTest {
  private static final ContextKey<String> TEST_KEY = ContextKey.named("test-key");
  private static OpenTelemetrySdk openTelemetry;

  @BeforeAll
  static void setUp() {
    openTelemetry = OpenTelemetrySdk.builder().build();
    GlobalOpenTelemetry.set(openTelemetry);
  }

  @AfterAll
  static void tearDown() {
    openTelemetry.close();
    GlobalOpenTelemetry.resetForTest();
  }

  @Test
  void nestedListenerProcessingScopePreservesOuterScope() {
    ScopedThreadSuppression scope = listenerProcessingScope();
    boolean outerScopeAcquired = scope.tryAcquire();
    try {
      assertThat(outerScopeAcquired).isTrue();
      boolean innerScopeAcquired = scope.tryAcquire();
      assertThat(innerScopeAcquired).isFalse();
      if (innerScopeAcquired) {
        scope.release();
      }
      assertThat(scope.isActive()).isTrue();
    } finally {
      if (outerScopeAcquired) {
        scope.release();
      }
    }
    assertThat(scope.isActive()).isFalse();
  }

  @Test
  void listenerProcessingScopeReleasesAfterException() {
    ScopedThreadSuppression scope = listenerProcessingScope();
    boolean scopeAcquired = scope.tryAcquire();

    assertThatIllegalStateException()
        .isThrownBy(() -> {
          try {
            throw new IllegalStateException("boom");
          } finally {
            if (scopeAcquired) {
              scope.release();
            }
          }
        });

    assertThat(scope.isActive()).isFalse();
  }

  @Test
  void failedReceivePreservesProcessParent() {
    Message<?> message = mock(Message.class);
    when(message.getTopicName()).thenReturn("test-topic");
    Consumer<?> consumer = mock(Consumer.class);
    when(consumer.getSubscription()).thenReturn("test-subscription");
    Context parent = Context.root().with(TEST_KEY, "parent");

    PulsarSingletons.startAndEndConsumerReceive(
        parent, message, Timer.start(), consumer, new IllegalStateException("receive failed"));

    assertThat(VirtualFieldStore.extractProcessParentContext(message).get(TEST_KEY))
        .isEqualTo("parent");
  }

  @Test
  void internalReceiveSuppressionPreservesSdkFuture() {
    CompletableFuture<Message<?>> receive = new CompletableFuture<>();
    CompletableFuture<Messages<?>> batch = new CompletableFuture<>();
    Consumer<?> consumer = mock(Consumer.class);
    ScopedThreadSuppression suppression = PulsarSingletons.internalReceiveSpanSuppression();
    boolean acquired = suppression.tryAcquire();
    try {
      assertThat(PulsarSingletons.wrap(receive, Timer.start(), consumer)).isSameAs(receive);
      assertThat(PulsarSingletons.wrapBatch(batch, Timer.start(), consumer)).isSameAs(batch);
    } finally {
      if (acquired) {
        suppression.release();
      }
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void cancellationTargetsSourceAndPreservesCompletionThreadContext(boolean batch) {
    CompletableFuture<Message<?>> receiveSource = new CompletableFuture<>();
    CompletableFuture<Messages<?>> batchSource = new CompletableFuture<>();
    Consumer<?> consumer = mock(Consumer.class);
    Context caller = Context.root().with(TEST_KEY, "caller");
    Context cancelling = Context.root().with(TEST_KEY, "cancelling");
    CompletableFuture<?> result;
    CompletableFuture<?> source = batch ? batchSource : receiveSource;
    try (Scope ignored = caller.makeCurrent()) {
      result =
          batch
              ? PulsarSingletons.wrapBatch(batchSource, Timer.start(), consumer)
              : PulsarSingletons.wrap(receiveSource, Timer.start(), consumer);
    }
    AtomicReference<Context> seen = new AtomicReference<>();
    result.whenComplete((value, error) -> {
      assertThat(error).isInstanceOf(CancellationException.class);
      seen.set(Context.current());
    });

    try (Scope ignored = cancelling.makeCurrent()) {
      assertThat(result.cancel(false)).isTrue();
      assertThat(result.isCancelled()).isTrue();
      assertThat(source.isCancelled()).isTrue();
      assertThat(seen.get()).isSameAs(cancelling);
      assertThat(Context.current()).isSameAs(cancelling);
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void absentMessageDoesNotInstallCapturedContext(boolean batch) {
    CompletableFuture<Message<?>> receiveSource = new CompletableFuture<>();
    CompletableFuture<Messages<?>> batchSource = new CompletableFuture<>();
    Consumer<?> consumer = mock(Consumer.class);
    Context caller = Context.root().with(TEST_KEY, "caller");
    Context completing = Context.root().with(TEST_KEY, "completing");
    CompletableFuture<?> result;
    try (Scope ignored = caller.makeCurrent()) {
      result =
          batch
              ? PulsarSingletons.wrapBatch(batchSource, Timer.start(), consumer)
              : PulsarSingletons.wrap(receiveSource, Timer.start(), consumer);
    }
    AtomicReference<Context> seen = new AtomicReference<>();
    result.whenComplete((value, error) -> seen.set(Context.current()));

    try (Scope ignored = completing.makeCurrent()) {
      if (batch) {
        Messages<?> empty = mock(Messages.class);
        when(empty.size()).thenReturn(0);
        batchSource.complete(empty);
      } else {
        receiveSource.complete(null);
      }
      assertThat(seen.get()).isSameAs(completing);
      assertThat(Context.current()).isSameAs(completing);
    }
    assertThat(result.isDone()).isTrue();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void suppressedReceiveDoesNotReplaceMessageStateOrInstallCapturedContext(boolean batch) {
    Message<?> message = mock(Message.class);
    when(message.getTopicName()).thenReturn("test-topic");
    Messages<?> messages = mock(Messages.class);
    when(messages.size()).thenReturn(1);
    when(messages.iterator()).thenAnswer(ignored -> singletonList(message).iterator());
    Consumer<?> consumer = mock(Consumer.class);
    when(consumer.getSubscription()).thenReturn("test-subscription");
    Context original = Context.root().with(TEST_KEY, "original");
    VirtualFieldStore.setProcessParentContext(message, original);
    Context caller =
        SpanKey.CONSUMER_RECEIVE.storeInContext(
            Context.root().with(TEST_KEY, "caller"), Span.getInvalid());
    Context completing = Context.root().with(TEST_KEY, "completing");
    CompletableFuture<Message<?>> receiveSource = new CompletableFuture<>();
    CompletableFuture<Messages<?>> batchSource = new CompletableFuture<>();
    CompletableFuture<?> result;
    try (Scope ignored = caller.makeCurrent()) {
      result =
          batch
              ? PulsarSingletons.wrapBatch(batchSource, Timer.start(), consumer)
              : PulsarSingletons.wrap(receiveSource, Timer.start(), consumer);
    }
    AtomicReference<Context> seen = new AtomicReference<>();
    result.thenAccept(value -> seen.set(Context.current()));

    try (Scope ignored = completing.makeCurrent()) {
      if (batch) {
        batchSource.complete(messages);
      } else {
        receiveSource.complete(message);
      }
      assertThat(seen.get()).isSameAs(completing);
      assertThat(Context.current()).isSameAs(completing);
    }
    assertThat(VirtualFieldStore.extractProcessParentContext(message)).isSameAs(original);
  }

  @Test
  void rejectedCancellationLeavesReceivePending() {
    CompletableFuture<Message<?>> source =
        new CompletableFuture<Message<?>>() {
          @Override
          public boolean cancel(boolean mayInterruptIfRunning) {
            return false;
          }
        };
    CompletableFuture<Message<?>> result =
        PulsarSingletons.wrap(source, Timer.start(), mock(Consumer.class));

    assertThat(result.cancel(false)).isFalse();
    assertThat(result.isDone()).isFalse();
    source.complete(null);
    assertThat(result.join()).isNull();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void successfulReceivePublishesUnderCapturedParentAndStoresMessageState(boolean batch) {
    Message<?> message = mock(Message.class);
    when(message.getTopicName()).thenReturn("test-topic");
    Messages<?> messages = mock(Messages.class);
    when(messages.size()).thenReturn(1);
    when(messages.iterator()).thenAnswer(ignored -> singletonList(message).iterator());
    Consumer<?> consumer = mock(Consumer.class);
    when(consumer.getSubscription()).thenReturn("test-subscription");
    Context caller = Context.root().with(TEST_KEY, "caller");
    Context completing = Context.root().with(TEST_KEY, "completing");
    CompletableFuture<Message<?>> receiveSource = new CompletableFuture<>();
    CompletableFuture<Messages<?>> batchSource = new CompletableFuture<>();
    CompletableFuture<?> result;
    try (Scope ignored = caller.makeCurrent()) {
      result =
          batch
              ? PulsarSingletons.wrapBatch(batchSource, Timer.start(), consumer)
              : PulsarSingletons.wrap(receiveSource, Timer.start(), consumer);
    }
    AtomicReference<Context> seen = new AtomicReference<>();
    result.whenComplete((value, error) -> seen.set(Context.current()));

    try (Scope ignored = completing.makeCurrent()) {
      if (batch) {
        batchSource.complete(messages);
      } else {
        receiveSource.complete(message);
      }
      assertThat(seen.get()).isSameAs(caller);
      assertThat(Context.current()).isSameAs(completing);
    }
    assertThat(VirtualFieldStore.extractProcessParentContext(message)).isSameAs(caller);
    assertThat(result.cancel(false)).isFalse();
    assertThat(batch ? batchSource.isCancelled() : receiveSource.isCancelled()).isFalse();
  }

  @Test
  void cancelledListenerReceivePublishesUnderCapturedParent() {
    Context caller = Context.root().with(TEST_KEY, "caller");
    CompletableFuture<Message<?>> source = new CompletableFuture<>();
    CompletableFuture<Message<?>> result;
    boolean acquired = listenerProcessingScope().tryAcquire();
    try (Scope ignored = caller.makeCurrent()) {
      result = PulsarSingletons.wrap(source, Timer.start(), mock(Consumer.class));
    } finally {
      if (acquired) {
        listenerProcessingScope().release();
      }
    }
    AtomicReference<Context> seen = new AtomicReference<>();
    result.whenComplete((value, error) -> seen.set(Context.current()));
    Context cancelling = Context.root().with(TEST_KEY, "cancelling");

    try (Scope ignored = cancelling.makeCurrent()) {
      assertThat(result.cancel(false)).isTrue();
      assertThat(seen.get()).isSameAs(caller);
      assertThat(Context.current()).isSameAs(cancelling);
    }
    assertThat(source.isCancelled()).isTrue();
  }

  @Test
  void asynchronousListenerReceivePropagatesCapturedParent() {
    Message<?> message = mock(Message.class);
    when(message.getTopicName()).thenReturn("test-topic");
    Consumer<?> consumer = mock(Consumer.class);
    when(consumer.getSubscription()).thenReturn("test-subscription");
    Context parent = Context.root().with(TEST_KEY, "parent");
    CompletableFuture<Message<?>> future = new CompletableFuture<>();
    CompletableFuture<Message<?>> wrapped;
    boolean listenerProcessingScopeAcquired = listenerProcessingScope().tryAcquire();
    try (Scope ignored = parent.makeCurrent()) {
      wrapped = PulsarSingletons.wrap(future, Timer.start(), consumer);
    } finally {
      if (listenerProcessingScopeAcquired) {
        listenerProcessingScope().release();
      }
    }
    CompletableFuture<String> callbackContext =
        wrapped.thenApply(unused -> Context.current().get(TEST_KEY));

    CompletableFuture.runAsync(() -> future.complete(message)).join();

    assertThat(wrapped.join()).isSameAs(message);
    assertThat(callbackContext.join()).isEqualTo("parent");
    assertThat(VirtualFieldStore.extractProcessParentContext(message).get(TEST_KEY))
        .isEqualTo("parent");
    assertThat(listenerProcessingScope().isActive()).isFalse();
  }
}
