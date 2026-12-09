/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.kafka.v2_7;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaConsumerContext;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaConsumerContextUtil;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaReceiveRequest;
import io.opentelemetry.javaagent.tooling.muzzle.NoMuzzle;
import java.lang.ref.WeakReference;
import javax.annotation.Nullable;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.springframework.kafka.listener.BatchInterceptor;

@SuppressWarnings("ThreadLocalUsage") // invocation state and retry tracking
final class InstrumentedBatchInterceptor<K, V> implements BatchInterceptor<K, V> {

  private static final ThreadLocal<WeakReference<ConsumerRecords<?, ?>>> lastProcessed =
      new ThreadLocal<>();

  private final Instrumenter<KafkaReceiveRequest, Void> batchProcessInstrumenter;
  @Nullable private final BatchInterceptor<K, V> decorated;
  private final ThreadLocal<BatchInvocation> currentInvocation = new ThreadLocal<>();
  private final ThreadLocal<PollState> currentPoll = new ThreadLocal<>();

  InstrumentedBatchInterceptor(
      Instrumenter<KafkaReceiveRequest, Void> batchProcessInstrumenter,
      @Nullable BatchInterceptor<K, V> decorated) {
    this.batchProcessInstrumenter = batchProcessInstrumenter;
    this.decorated = decorated;
  }

  @Override
  public ConsumerRecords<K, V> intercept(ConsumerRecords<K, V> records, Consumer<K, V> consumer) {
    closeCompletedInvocations();
    PollState poll = currentPoll.get();
    if (poll != null && poll.cleared) {
      // Partition sub-batches can follow clearThreadState without another physical poll.
      if (poll.previous != null) {
        poll.previous.completedNestedBatch = false;
      }
      currentPoll.set(new PollState(poll.previous, currentInvocation.get(), consumer));
    }
    Context parentContext = getParentContext(records);

    KafkaReceiveRequest request = KafkaReceiveRequest.create(records, consumer);
    Context context = null;
    if (batchProcessInstrumenter.shouldStart(parentContext, request) && !skipProcessing(records)) {
      context = batchProcessInstrumenter.start(parentContext, request);
    }
    BatchInvocation invocation = new BatchInvocation(request, context, currentInvocation.get());
    currentInvocation.set(invocation);
    PollState callbackPoll = enterCallback();
    try {
      ConsumerRecords<K, V> result =
          decorated == null ? records : decorated.intercept(records, consumer);
      if (result == null || context == null) {
        end(invocation, null);
      }
      return result;
    } catch (Throwable t) {
      end(invocation, t);
      throw t;
    } finally {
      exitCallback(callbackPoll);
    }
  }

  private static boolean skipProcessing(ConsumerRecords<?, ?> records) {
    WeakReference<ConsumerRecords<?, ?>> reference = lastProcessed.get();
    return reference != null && reference.get() == records;
  }

  private static Context getParentContext(ConsumerRecords<?, ?> records) {
    KafkaConsumerContext consumerContext = KafkaConsumerContextUtil.get(records);
    Context receiveContext = consumerContext.getContext();

    // use the receive CONSUMER span as parent if it's available
    return receiveContext != null ? receiveContext : Context.current();
  }

  @Override
  public void success(ConsumerRecords<K, V> records, Consumer<K, V> consumer) {
    closeCompletedInvocations();
    BatchInvocation invocation = currentInvocation.get();
    PollState callbackPoll = enterCallback();
    if (callbackPoll != null
        && callbackPoll.previous != null
        && callbackPoll.previous.activeCallbacks == 0) {
      callbackPoll.completedBatch = true;
    }
    try {
      if (decorated != null) {
        decorated.success(records, consumer);
      }
    } catch (Throwable t) {
      if (invocation != null) {
        invocation.error = t;
      }
      throw t;
    } finally {
      end(invocation, invocation == null ? null : invocation.error);
      exitCallback(callbackPoll);
    }
  }

  @Override
  public void failure(ConsumerRecords<K, V> records, Exception exception, Consumer<K, V> consumer) {
    closeCompletedInvocations();
    BatchInvocation invocation = currentInvocation.get();
    PollState callbackPoll = enterCallback();
    if (callbackPoll != null
        && callbackPoll.previous != null
        && callbackPoll.previous.activeCallbacks == 0) {
      callbackPoll.completedBatch = true;
    }
    try {
      if (decorated != null) {
        decorated.failure(records, exception, consumer);
      }
    } finally {
      end(invocation, exception);
      exitCallback(callbackPoll);
    }
  }

  private boolean end(@Nullable BatchInvocation invocation, @Nullable Throwable error) {
    return end(invocation, error, true);
  }

  private boolean end(
      @Nullable BatchInvocation invocation, @Nullable Throwable error, boolean markProcessed) {
    if (invocation == null) {
      return false;
    }
    boolean canClose =
        currentInvocation.get() == invocation
            && (invocation.scope == null || invocation.context == Context.current());
    KafkaReceiveRequest request = invocation.request;
    // Completion releases the payload even when a later composite delegate still owns a scope.
    invocation.request = null;
    invocation.error = null;
    if (canClose) {
      // Record that this invocation has left the thread-state stack. A boundary captured while
      // it was still deferred must skip it instead of treating it as a valid checkpoint.
      invocation.popped = true;
      if (invocation.previous == null) {
        currentInvocation.remove();
      } else {
        currentInvocation.set(invocation.previous);
      }
      if (invocation.scope != null) {
        invocation.scope.close();
      }
    }
    if (request != null && invocation.context != null) {
      batchProcessInstrumenter.end(invocation.context, request, null, error);
      if (markProcessed) {
        lastProcessed.set(new WeakReference<>(request.getRecords()));
      }
    }
    return canClose;
  }

  @NoMuzzle // method was added in 2.8.0
  @Override
  public void setupThreadState(Consumer<?, ?> consumer) {
    closeCompletedInvocations();
    PollState poll = currentPoll.get();
    PollState setupPoll =
        new PollState(
            poll != null && poll.cleared ? poll.previous : poll, currentInvocation.get(), consumer);
    if (poll != null && poll.cleared && poll.previous != null) {
      poll.previous.completedNestedBatch = false;
    }
    currentPoll.set(setupPoll);
    PollState callbackPoll = enterCallback();
    try {
      if (decorated != null) {
        decorated.setupThreadState(consumer);
      }
    } finally {
      exitCallback(callbackPoll);
    }
  }

  @NoMuzzle // method was added in 2.8.0
  @Override
  public void clearThreadState(Consumer<?, ?> consumer) {
    closeCompletedInvocations();
    PollState poll = currentPoll.get();
    if (poll != null && poll.cleared) {
      // Only an enclosing clear outside its application callback can consume the outer boundary.
      if (poll.previous != null && poll.previous.completedNestedBatch) {
        poll.previous.completedNestedBatch = false;
        poll = null;
      } else {
        poll = poll.previous != null && poll.previous.activeCallbacks == 0 ? poll.previous : null;
      }
    }
    // A composite may clear a filtered sub-batch without calling this interceptor.
    if (poll != null && (poll.cleared || poll.consumer.get() != consumer)) {
      poll = null;
    }
    // A candidate that already has an active callback belongs to an enclosing callback and must
    // not be consumed by this clear. Only this candidate is rejected; ancestors stay eligible.
    if (poll != null && poll.activeCallbacks > 0) {
      poll = null;
    }
    BatchInvocation checkpoint = poll == null ? null : poll.previousInvocation;
    if (poll != null) {
      // Consume this boundary before invoking application code that can reenter the interceptor.
      poll.cleared = true;
      currentPoll.set(poll);
    }
    PollState callbackPoll = enterCallback();
    try {
      if (poll != null) {
        endUnfinishedInvocations(checkpoint, true);
      }
      if (decorated != null) {
        decorated.clearThreadState(consumer);
      }
    } finally {
      if (poll != null) {
        // An early intercept can be followed by failed transaction startup without either
        // completion callback. A delegate's intercept scope must close before our scope.
        endUnfinishedInvocations(checkpoint, false);
        if (poll.previous != null
            && poll.completedBatch
            && poll.previous.activeCallbacks == 0
            && poll.previousInvocation != null) {
          poll.previous.completedNestedBatch = true;
        }
        // A cleared boundary can remain until the next partition or enclosing clear.
        poll.previousInvocation = null;
        currentPoll.set(poll);
      }
      exitCallback(callbackPoll);
    }
  }

  private void endUnfinishedInvocations(
      @Nullable BatchInvocation checkpoint, boolean onlyCurrentScopes) {
    BatchInvocation invocation;
    while ((invocation = currentInvocation.get()) != null) {
      // Resolve the boundary on every iteration: an invocation that was deferred when the
      // boundary was captured may have been popped since, and must not stop the cleanup at a
      // stale (already unlinked) node.
      BatchInvocation boundary = resolveCheckpoint(checkpoint);
      if (invocation == boundary) {
        break;
      }
      if (onlyCurrentScopes
          && invocation.scope != null
          && invocation.context != Context.current()) {
        break;
      }
      if (!end(invocation, invocation.error, false)) {
        break;
      }
    }
  }

  @Nullable
  private static BatchInvocation resolveCheckpoint(@Nullable BatchInvocation checkpoint) {
    BatchInvocation resolved = checkpoint;
    while (resolved != null && resolved.popped) {
      resolved = resolved.previous;
    }
    return resolved;
  }

  private void closeCompletedInvocations() {
    BatchInvocation invocation;
    while ((invocation = currentInvocation.get()) != null && invocation.request == null) {
      if (!end(invocation, null)) {
        break;
      }
    }
  }

  @Nullable
  private PollState enterCallback() {
    PollState poll = currentPoll.get();
    if (poll != null) {
      poll.activeCallbacks++;
    }
    return poll;
  }

  private void exitCallback(@Nullable PollState poll) {
    if (poll != null) {
      poll.activeCallbacks--;
      PollState nestedPoll = currentPoll.get();
      if (nestedPoll != null && nestedPoll.cleared && nestedPoll.previous == poll) {
        currentPoll.set(poll);
      }
    }
  }

  private static class BatchInvocation {
    @Nullable KafkaReceiveRequest request;
    @Nullable final Context context;
    @Nullable final Scope scope;
    @Nullable final BatchInvocation previous;
    @Nullable Throwable error;
    boolean popped;

    BatchInvocation(
        KafkaReceiveRequest request,
        @Nullable Context context,
        @Nullable BatchInvocation previous) {
      this.request = request;
      this.context = context;
      this.previous = previous;
      this.scope = context == null ? null : context.makeCurrent();
    }
  }

  private static class PollState {
    @Nullable final PollState previous;
    @Nullable BatchInvocation previousInvocation;
    final WeakReference<Consumer<?, ?>> consumer;
    boolean cleared;
    boolean completedBatch;
    boolean completedNestedBatch;
    int activeCallbacks;

    PollState(
        @Nullable PollState previous,
        @Nullable BatchInvocation previousInvocation,
        @Nullable Consumer<?, ?> consumer) {
      this.previous = previous;
      this.previousInvocation = previousInvocation;
      this.consumer = new WeakReference<>(consumer);
    }
  }
}
