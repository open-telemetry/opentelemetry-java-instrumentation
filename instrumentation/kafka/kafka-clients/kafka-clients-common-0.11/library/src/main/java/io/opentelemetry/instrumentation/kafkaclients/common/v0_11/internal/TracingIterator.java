/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal;

import static java.util.Objects.requireNonNull;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.internal.SpanKey;
import java.util.Iterator;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import org.apache.kafka.clients.consumer.ConsumerRecord;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public class TracingIterator<K, V> implements Iterator<ConsumerRecord<K, V>> {

  private final Iterator<ConsumerRecord<K, V>> delegateIterator;
  private final Instrumenter<KafkaProcessRequest, Void> instrumenter;
  private final BooleanSupplier wrappingEnabled;
  private final KafkaConsumerContext consumerContext;
  @Nullable private final Context receiveParentContext;

  /*
   * Note: this may potentially create problems if this iterator is used from different threads. But
   * at the moment we cannot do much about this.
   */
  @Nullable private KafkaProcessRequest currentRequest;
  @Nullable private Context currentContext;
  @Nullable private Scope currentScope;

  TracingIterator(
      Iterator<ConsumerRecord<K, V>> delegateIterator,
      Instrumenter<KafkaProcessRequest, Void> instrumenter,
      BooleanSupplier wrappingEnabled,
      KafkaConsumerContext consumerContext) {
    this.delegateIterator = delegateIterator;
    this.instrumenter = instrumenter;
    this.wrappingEnabled = wrappingEnabled;
    this.consumerContext = consumerContext;
    Context receiveContext = consumerContext.getContext();
    this.receiveParentContext =
        receiveContext == null
            ? null
            : KafkaConsumerContextUtil.withoutLeakedProcessSpan(receiveContext);
  }

  public static <K, V> Iterator<ConsumerRecord<K, V>> wrap(
      Iterator<ConsumerRecord<K, V>> delegateIterator,
      Instrumenter<KafkaProcessRequest, Void> instrumenter,
      BooleanSupplier wrappingEnabled,
      KafkaConsumerContext consumerContext) {
    if (wrappingEnabled.getAsBoolean()) {
      return new TracingIterator<>(
          delegateIterator, instrumenter, wrappingEnabled, consumerContext);
    }
    return delegateIterator;
  }

  @Override
  public boolean hasNext() {
    closeScopeAndEndSpan();
    return delegateIterator.hasNext();
  }

  @Override
  public ConsumerRecord<K, V> next() {
    // in case they didn't call hasNext()...
    closeScopeAndEndSpan();

    // use the receive CONSUMER as parent if it's available
    Context parentContext =
        receiveParentContext != null
            ? receiveParentContext
            : KafkaConsumerContextUtil.withoutLeakedProcessSpan(Context.current());
    ConsumerRecord<K, V> next = delegateIterator.next();
    if (next != null && wrappingEnabled.getAsBoolean()) {
      BooleanSupplier rawProcessingEligibility =
          KafkaConsumerContextUtil.getRawProcessingEligibility(next);
      if (rawProcessingEligibility != null && !rawProcessingEligibility.getAsBoolean()) {
        return next;
      }
      KafkaProcessRequest request = KafkaProcessRequest.create(consumerContext, next);
      Context suppressionContext = parentContext;
      if (receiveParentContext != null && rawProcessingEligibility != null) {
        // A client-owned poll can run during unrelated processing. Ignore its Process span
        // marker, but keep invalid markers installed by explicit suppression.
        Span enclosingProcessSpan = SpanKey.CONSUMER_PROCESS.fromContextOrNull(parentContext);
        if (enclosingProcessSpan != null && enclosingProcessSpan.getSpanContext().isValid()) {
          suppressionContext = SpanKey.CONSUMER_PROCESS.maskInContext(parentContext);
        }
      }
      if (!instrumenter.shouldStart(suppressionContext, request)) {
        return next;
      }
      currentRequest = request;
      currentContext = instrumenter.start(parentContext, request);
      currentContext =
          KafkaConsumerContextUtil.withProcessParentSpan(currentContext, parentContext);
      currentScope = currentContext.makeCurrent();
    }
    return next;
  }

  @Override
  public void forEachRemaining(Consumer<? super ConsumerRecord<K, V>> action) {
    requireNonNull(action);
    while (hasNext()) {
      ConsumerRecord<K, V> record = next();
      try {
        action.accept(record);
      } catch (Throwable t) {
        closeScopeAndEndSpan(t);
        throw t;
      }
      closeScopeAndEndSpan();
    }
  }

  void closeScopeAndEndSpan() {
    closeScopeAndEndSpan(null);
  }

  void closeScopeAndEndSpan(@Nullable Throwable error) {
    if (currentScope != null) {
      currentScope.close();
      instrumenter.end(currentContext, currentRequest, null, error);
      currentScope = null;
      currentRequest = null;
      currentContext = null;
    }
  }

  @Override
  public void remove() {
    delegateIterator.remove();
  }
}
