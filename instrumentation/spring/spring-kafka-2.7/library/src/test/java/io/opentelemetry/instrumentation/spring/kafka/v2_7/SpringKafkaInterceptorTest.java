/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.kafka.v2_7;

import static io.opentelemetry.api.common.AttributeKey.longKey;
import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.instrumentation.testing.junit.messaging.KafkaMessagingMetricsAssertions.assertProcessDurationMetrics;
import static io.opentelemetry.instrumentation.testing.junit.messaging.KafkaMessagingMetricsAssertions.assertProcessMetricPointCounts;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_BATCH_MESSAGE_COUNT;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_DESTINATION_NAME;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_DESTINATION_PARTITION_ID;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_OPERATION_NAME;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_OPERATION_TYPE;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Collections.singletonList;
import static java.util.Collections.singletonMap;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaConsumerContextUtil;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaInstrumenterFactory;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.TracingIterator;
import io.opentelemetry.instrumentation.test.utils.GcUtils;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.SpanDataAssert;
import io.opentelemetry.sdk.trace.data.LinkData;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.lang.ref.WeakReference;
import java.time.Duration;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.kafka.listener.BatchInterceptor;
import org.springframework.kafka.listener.CompositeBatchInterceptor;
import org.springframework.kafka.listener.RecordInterceptor;

@SuppressWarnings({"deprecation", "unchecked"}) // deprecated semconv and generic interceptor mocks
class SpringKafkaInterceptorTest {

  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.spring-kafka-2.7";
  private static final SpanContext FIRST_CREATION =
      SpanContext.createFromRemoteParent(
          "11111111111111111111111111111111",
          "1111111111111111",
          TraceFlags.getSampled(),
          TraceState.getDefault());
  private static final SpanContext SECOND_CREATION =
      SpanContext.createFromRemoteParent(
          "22222222222222222222222222222222",
          "2222222222222222",
          TraceFlags.getSampled(),
          TraceState.getDefault());

  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  private final SpringKafkaTelemetry telemetry =
      SpringKafkaTelemetry.builder(testing.getOpenTelemetry())
          .setMessagingReceiveTelemetryEnabled(true)
          .build();

  @Test
  void clearThreadStateEndsUnfinishedBatchAndRestoresEnclosingInvocation() {
    BatchInterceptor<String, String> interceptor = telemetry.createBatchInterceptor();
    ConsumerRecords<String, String> outer =
        records(new ConsumerRecord<>("orders", 0, 1, "outer", "value"));
    ConsumerRecords<String, String> inner =
        records(new ConsumerRecord<>("orders", 0, 2, "inner", "value"));
    Context parent = Context.current();
    KafkaConsumerContextUtil.set(inner, KafkaConsumerContextUtil.create(parent, null, null, null));

    interceptor.setupThreadState(null);
    interceptor.intercept(outer, null);
    Context outerContext = Context.current();
    interceptor.setupThreadState(null);
    interceptor.intercept(inner, null);
    interceptor.clearThreadState(null);
    assertThat(Context.current()).isSameAs(outerContext);
    interceptor.clearThreadState(null);
    assertThat(Context.current()).isSameAs(parent);

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> assertBatchSpan(span, 1, "0", null).hasNoParent()),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> assertBatchSpan(span, 1, "0", null).hasNoParent()));
    assertProcessDurationMetrics(testing, INSTRUMENTATION_NAME, "orders", null, "0", 2, null);
  }

  @ParameterizedTest
  @CsvSource({"false,false", "true,false", "false,true", "true,true"})
  void filteredNestedPartitionDoesNotClearOuterConsumer(
      boolean completeOuter, boolean sameConsumer) {
    Consumer<String, String> outerConsumer = mock();
    Consumer<String, String> innerConsumer = sameConsumer ? outerConsumer : mock();
    ConsumerRecords<String, String> outer =
        records(new ConsumerRecord<>("orders", 0, 1, "outer", "value"));
    ConsumerRecords<String, String> inner =
        records(new ConsumerRecord<>("orders", 0, 2, "inner", "value"));
    ConsumerRecords<String, String> filtered =
        records(new ConsumerRecord<>("orders", 1, 3, "filtered", "value"));
    ConsumerRecords<String, String> next =
        records(new ConsumerRecord<>("orders", 2, 4, "next", "value"));
    BatchInterceptor<String, String> filter =
        (records, consumer) -> records == filtered ? null : records;
    BatchInterceptor<String, String> decorated = mock();
    when(decorated.intercept(any(), any())).thenAnswer(invocation -> invocation.getArgument(0));
    BatchInterceptor<String, String> interceptor =
        new CompositeBatchInterceptor<>(filter, telemetry.createBatchInterceptor(decorated));
    Context parent = Context.current();
    KafkaConsumerContextUtil.set(inner, KafkaConsumerContextUtil.create(parent, null, null, null));
    KafkaConsumerContextUtil.set(next, KafkaConsumerContextUtil.create(parent, null, null, null));

    when(decorated.intercept(outer, outerConsumer))
        .thenAnswer(invocation -> {
          Context outerContext = Context.current();
          Span outerSpan = Span.current();
          interceptor.setupThreadState(innerConsumer);
          interceptor.intercept(inner, innerConsumer);
          interceptor.clearThreadState(innerConsumer);
          assertThat(interceptor.intercept(filtered, innerConsumer)).isNull();
          interceptor.clearThreadState(innerConsumer);
          assertThat(Context.current()).isSameAs(outerContext);
          assertThat(outerSpan.isRecording()).isTrue();

          if (!completeOuter) {
            interceptor.intercept(next, innerConsumer);
            interceptor.clearThreadState(innerConsumer);
            assertThat(Context.current()).isSameAs(outerContext);
            assertThat(outerSpan.isRecording()).isTrue();
          }
          testing.runWithSpan("outer callback", () -> {});
          return outer;
        });
    interceptor.setupThreadState(outerConsumer);
    interceptor.intercept(outer, outerConsumer);
    Span outerSpan = Span.current();
    if (completeOuter) {
      interceptor.success(outer, outerConsumer);
    }
    interceptor.clearThreadState(outerConsumer);
    assertThat(Context.current()).isSameAs(parent);
    assertThat(outerSpan.isRecording()).isFalse();

    if (completeOuter) {
      testing.waitAndAssertTraces(
          trace ->
              trace.hasSpansSatisfyingExactly(
                  span -> assertBatchSpan(span, 1, "0", null).hasNoParent(),
                  span -> span.hasName("outer callback").hasParent(trace.getSpan(0))),
          trace ->
              trace.hasSpansSatisfyingExactly(
                  span -> assertBatchSpan(span, 1, "0", null).hasNoParent()));
    } else {
      testing.waitAndAssertTraces(
          trace ->
              trace.hasSpansSatisfyingExactly(
                  span -> assertBatchSpan(span, 1, "0", null).hasNoParent(),
                  span -> span.hasName("outer callback").hasParent(trace.getSpan(0))),
          trace ->
              trace.hasSpansSatisfyingExactly(
                  span -> assertBatchSpan(span, 1, "0", null).hasNoParent()),
          trace ->
              trace.hasSpansSatisfyingExactly(
                  span -> assertBatchSpan(span, 1, "2", null).hasNoParent()));
    }
    assertProcessDurationMetrics(testing, INSTRUMENTATION_NAME, "orders", null, "0", 2, null);
    if (!completeOuter) {
      assertProcessDurationMetrics(testing, INSTRUMENTATION_NAME, "orders", null, "2", 1, null);
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void reentrantSetupRestoresBatchBoundary(boolean throwAfterNestedSetup) {
    Consumer<String, String> outerConsumer = mock();
    Consumer<String, String> innerConsumer = mock();
    Consumer<String, String> nestedConsumer = mock();
    ConsumerRecords<String, String> outer =
        records(new ConsumerRecord<>("orders", 0, 1, "outer", "value"));
    ConsumerRecords<String, String> inner =
        records(new ConsumerRecord<>("orders", 1, 2, "inner", "value"));
    ConsumerRecords<String, String> nested =
        records(new ConsumerRecord<>("orders", 2, 3, "nested", "value"));
    BatchInterceptor<String, String> decorated = mock();
    BatchInterceptor<String, String> interceptor = telemetry.createBatchInterceptor(decorated);
    Context parent = Context.current();
    IllegalStateException error = new IllegalStateException("decorated setup");
    when(decorated.intercept(any(), any())).thenAnswer(invocation -> invocation.getArgument(0));
    doAnswer(
            invocation -> {
              interceptor.setupThreadState(nestedConsumer);
              interceptor.intercept(nested, nestedConsumer);
              interceptor.success(nested, nestedConsumer);
              interceptor.clearThreadState(nestedConsumer);
              if (throwAfterNestedSetup) {
                throw error;
              }
              return null;
            })
        .when(decorated)
        .setupThreadState(innerConsumer);

    interceptor.setupThreadState(outerConsumer);
    interceptor.intercept(outer, outerConsumer);
    Span outerSpan = Span.current();
    Context outerContext = Context.current();
    Context nestedParent = Context.root().with(Span.fromContext(outerContext));
    KafkaConsumerContextUtil.set(
        inner, KafkaConsumerContextUtil.create(nestedParent, null, null, null));
    KafkaConsumerContextUtil.set(
        nested, KafkaConsumerContextUtil.create(nestedParent, null, null, null));
    if (throwAfterNestedSetup) {
      assertThatThrownBy(() -> interceptor.setupThreadState(innerConsumer)).isSameAs(error);
      interceptor.clearThreadState(innerConsumer);
    } else {
      interceptor.setupThreadState(innerConsumer);
      interceptor.intercept(inner, innerConsumer);
      interceptor.clearThreadState(innerConsumer);
      assertThat(Context.current()).isSameAs(outerContext);
    }
    interceptor.clearThreadState(outerConsumer);
    assertThat(Context.current()).isSameAs(parent);
    assertThat(outerSpan.isRecording()).isFalse();

    if (throwAfterNestedSetup) {
      testing.waitAndAssertTraces(trace ->
          trace.hasSpansSatisfyingExactly(
              span -> assertBatchSpan(span, 1, "0", null).hasNoParent(),
              span -> assertBatchSpan(span, 1, "2", null).hasParent(trace.getSpan(0))));
    } else {
      testing.waitAndAssertTraces(trace ->
          trace.hasSpansSatisfyingExactly(
              span -> assertBatchSpan(span, 1, "0", null).hasNoParent(),
              span -> assertBatchSpan(span, 1, "2", null).hasParent(trace.getSpan(0)),
              span -> assertBatchSpan(span, 1, "1", null).hasParent(trace.getSpan(0))));
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void unfinishedBatchClosesScopesInDelegateOrder(boolean scopeOpenedInIntercept) {
    Context parent = Context.current();
    Context delegateContext = parent.with(ContextKey.named("delegate"), true);
    AtomicReference<Scope> delegateScope = new AtomicReference<>();
    BatchInterceptor<String, String> decorated =
        new BatchInterceptor<String, String>() {
          @Override
          public void setupThreadState(Consumer<?, ?> consumer) {
            if (!scopeOpenedInIntercept) {
              delegateScope.set(delegateContext.makeCurrent());
            }
          }

          @Override
          public ConsumerRecords<String, String> intercept(
              ConsumerRecords<String, String> records, Consumer<String, String> consumer) {
            if (scopeOpenedInIntercept) {
              delegateScope.set(delegateContext.makeCurrent());
            }
            return records;
          }

          @Override
          public void clearThreadState(Consumer<?, ?> consumer) {
            assertThat(Context.current()).isSameAs(delegateContext);
            delegateScope.get().close();
          }
        };
    BatchInterceptor<String, String> interceptor = telemetry.createBatchInterceptor(decorated);
    ConsumerRecords<String, String> batch =
        records(new ConsumerRecord<>("orders", 0, 1, "key", "value"));
    interceptor.setupThreadState(null);
    interceptor.intercept(batch, null);
    interceptor.clearThreadState(null);
    assertThat(Context.current()).isSameAs(parent);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span -> assertBatchSpan(span, 1, "0", null).hasNoParent()));
  }

  @Test
  void delegateClearCanReenterAndThrowWithoutLeakingBatchState() {
    Context parent = Context.current();
    BatchInterceptor<String, String> decorated = mock();
    when(decorated.intercept(any(), isNull())).thenAnswer(invocation -> invocation.getArgument(0));
    BatchInterceptor<String, String> interceptor = telemetry.createBatchInterceptor(decorated);
    ConsumerRecords<String, String> outer =
        records(new ConsumerRecord<>("orders", 0, 1, "outer", "value"));
    ConsumerRecords<String, String> inner =
        records(new ConsumerRecord<>("orders", 0, 2, "inner", "value"));
    IllegalStateException error = new IllegalStateException("delegate clear");
    KafkaConsumerContextUtil.set(inner, KafkaConsumerContextUtil.create(parent, null, null, null));
    AtomicReference<Scope> delegateScope = new AtomicReference<>();
    when(decorated.intercept(outer, null))
        .thenAnswer(invocation -> {
          delegateScope.set(
              Context.current().with(ContextKey.named("delegate"), true).makeCurrent());
          return outer;
        });
    AtomicBoolean reentered = new AtomicBoolean();
    doAnswer(
            invocation -> {
              if (reentered.compareAndSet(false, true)) {
                try {
                  interceptor.setupThreadState(null);
                  interceptor.intercept(inner, null);
                  interceptor.success(inner, null);
                  interceptor.clearThreadState(null);
                } finally {
                  delegateScope.get().close();
                }
                throw error;
              }
              return null;
            })
        .when(decorated)
        .clearThreadState(null);

    interceptor.setupThreadState(null);
    interceptor.intercept(outer, null);
    assertThatThrownBy(() -> interceptor.clearThreadState(null)).isSameAs(error);
    assertThat(Context.current()).isSameAs(parent);

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> assertBatchSpan(span, 1, "0", null).hasNoParent()),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> assertBatchSpan(span, 1, "0", null).hasNoParent()));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void completedBatchDefersScopeCleanupUntilDelegateClear(boolean fail) {
    Context parent = Context.current();
    BatchInterceptor<String, String> decorated = mock();
    AtomicReference<Scope> delegateScope = new AtomicReference<>();
    when(decorated.intercept(any(), isNull()))
        .thenAnswer(invocation -> {
          delegateScope.set(
              Context.current().with(ContextKey.named("delegate"), true).makeCurrent());
          return invocation.getArgument(0);
        });
    doAnswer(
            invocation -> {
              delegateScope.get().close();
              return null;
            })
        .when(decorated)
        .clearThreadState(null);
    BatchInterceptor<String, String> interceptor = telemetry.createBatchInterceptor(decorated);
    ConsumerRecords<String, String> batch =
        records(new ConsumerRecord<>("orders", 0, 1, "key", "value"));
    IllegalStateException error = new IllegalStateException("listener");
    interceptor.setupThreadState(null);
    interceptor.intercept(batch, null);
    Context delegateContext = Context.current();
    if (fail) {
      interceptor.failure(batch, error, null);
    } else {
      interceptor.success(batch, null);
    }
    assertThat(Context.current()).isSameAs(delegateContext);
    interceptor.clearThreadState(null);
    assertThat(Context.current()).isSameAs(parent);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> assertBatchSpan(span, 1, "0", fail ? error : null).hasNoParent()));
    assertProcessMetricPointCounts(testing, INSTRUMENTATION_NAME, 1);
  }

  @ParameterizedTest
  @CsvSource({"false,false", "true,false", "false,true"})
  void laterCompositeDelegateDefersOnlyScopeCleanup(boolean fail, boolean skipCompletion)
      throws InterruptedException, TimeoutException {
    Context parent = Context.current();
    ContextKey<Boolean> delegateKey = ContextKey.named("delegate");
    AtomicReference<Scope> delegateScope = new AtomicReference<>();
    AtomicReference<Context> processingContext = new AtomicReference<>();
    BatchInterceptor<String, String> delegate =
        new BatchInterceptor<String, String>() {
          @Override
          public ConsumerRecords<String, String> intercept(
              ConsumerRecords<String, String> records, Consumer<String, String> consumer) {
            processingContext.set(Context.current());
            delegateScope.set(Context.current().with(delegateKey, true).makeCurrent());
            return records;
          }

          @Override
          public void clearThreadState(Consumer<?, ?> consumer) {
            Scope scope = delegateScope.getAndSet(null);
            if (scope != null) {
              assertThat(Context.current().get(delegateKey)).isTrue();
              scope.close();
            }
          }
        };
    BatchInterceptor<String, String> interceptor =
        new CompositeBatchInterceptor<>(telemetry.createBatchInterceptor(), delegate);
    interceptor.setupThreadState(null);
    WeakReference<ConsumerRecords<String, String>> payload =
        interceptAndCompleteBatch(interceptor, fail, skipCompletion);
    Context delegateContext = Context.current();
    if (!skipCompletion) {
      GcUtils.awaitGc(payload, Duration.ofSeconds(10));
      assertThat(Context.current()).isSameAs(delegateContext);
    }
    interceptor.clearThreadState(null);
    // Registration-order clear restores our context, but only our next callback may close it.
    assertThat(Context.current()).isSameAs(processingContext.get());
    GcUtils.awaitGc(payload, Duration.ofSeconds(10));
    for (int i = 0; i < 2; i++) {
      interceptor.setupThreadState(null);
      assertThat(Context.current()).isSameAs(parent);
      testing.runWithSpan("empty poll", () -> {});
      interceptor.clearThreadState(null);
    }

    ConsumerRecords<String, String> next =
        records(new ConsumerRecord<>("orders", 1, 2, "next", "value"));
    interceptor.setupThreadState(null);
    interceptor.intercept(next, null);
    testing.runWithSpan("listener", () -> {});
    interceptor.success(next, null);
    interceptor.clearThreadState(null);
    interceptor.setupThreadState(null);
    assertThat(Context.current()).isSameAs(parent);
    interceptor.intercept(next, null);
    interceptor.success(next, null);
    interceptor.clearThreadState(null);
    assertThat(Context.current()).isSameAs(parent);

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                assertBatchSpan(span, 1, "0", fail ? new IllegalStateException("listener") : null)
                    .hasNoParent()),
        trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("empty poll").hasNoParent()),
        trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("empty poll").hasNoParent()),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> assertBatchSpan(span, 1, "1", null).hasNoParent(),
                span -> span.hasName("listener").hasParent(trace.getSpan(0))));
    assertProcessMetricPointCounts(testing, INSTRUMENTATION_NAME, 2);
  }

  private static WeakReference<ConsumerRecords<String, String>> interceptAndCompleteBatch(
      BatchInterceptor<String, String> interceptor, boolean fail, boolean skipCompletion) {
    ConsumerRecords<String, String> batch =
        records(new ConsumerRecord<>("orders", 0, 1, "key", "value"));
    IllegalStateException error = new IllegalStateException("listener");
    interceptor.intercept(batch, null);
    Span span = Span.current();
    if (!skipCompletion) {
      if (fail) {
        interceptor.failure(batch, error, null);
      } else {
        interceptor.success(batch, null);
      }
      assertThat(span.isRecording()).isFalse();
    }
    return new WeakReference<>(batch);
  }

  @Test
  void batchScopeSuppressesNestedRawProcessing() {
    BatchInterceptor<String, String> interceptor = telemetry.createBatchInterceptor();
    ConsumerRecords<String, String> records =
        records(new ConsumerRecord<>("orders", 0, 1, "outer", "value"));
    ConsumerRecord<String, String> nested = new ConsumerRecord<>("orders", 0, 2, "nested", "value");
    Context parent = Context.current();
    interceptor.intercept(records, null);
    Iterator<ConsumerRecord<String, String>> iterator =
        TracingIterator.wrap(
            singletonList(nested).iterator(),
            new KafkaInstrumenterFactory(
                    testing.getOpenTelemetry(), "io.opentelemetry.kafka-clients-2.6")
                .setMessagingReceiveTelemetryEnabled(true)
                .createConsumerProcessInstrumenter(),
            () -> true,
            KafkaConsumerContextUtil.create(null, null, null, null));
    iterator.next();
    assertThat(iterator.hasNext()).isFalse();
    interceptor.success(records, null);
    assertThat(Context.current()).isSameAs(parent);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span -> assertBatchSpan(span, 1, "0", null).hasNoParent()));
  }

  @Test
  void retainedRecordRetryRecordsBothAttempts() {
    RecordInterceptor<String, String> interceptor = telemetry.createRecordInterceptor();
    ConsumerRecord<String, String> record = new ConsumerRecord<>("orders", 0, 1, "key", "value");
    Context parentContext = Context.current();
    IllegalStateException error = new IllegalStateException("first attempt");

    assertThat(interceptor.intercept(record, null)).isSameAs(record);
    interceptor.failure(record, error, null);
    assertThat(Context.current()).isSameAs(parentContext);
    assertThat(interceptor.intercept(record, null)).isSameAs(record);
    interceptor.success(record, null);
    assertThat(Context.current()).isSameAs(parentContext);

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> assertRecordSpan(span, record, error).hasNoParent().hasLinks()),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> assertRecordSpan(span, record, null).hasNoParent().hasLinks()));
    assertProcessDurationMetrics(testing, INSTRUMENTATION_NAME, "orders", null, "0", 1, null);
    assertProcessMetricPointCounts(testing, INSTRUMENTATION_NAME, 2);
  }

  @Test
  void nextRecordInThreadStateDoesNotInheritThePreviousFailure() {
    InstrumentedRecordInterceptor<String, String> interceptor =
        (InstrumentedRecordInterceptor<String, String>)
            telemetry.<String, String>createRecordInterceptor();
    ConsumerRecord<String, String> first = new ConsumerRecord<>("orders", 0, 1, "first", "value");
    ConsumerRecord<String, String> second = new ConsumerRecord<>("orders", 0, 2, "second", "value");
    Context parentContext = Context.current();
    IllegalStateException error = new IllegalStateException("first record");

    interceptor.setupThreadState(null);
    try {
      interceptor.intercept(first, null);
      Span firstSpan = Span.current();
      interceptor.failure(first, error, null);
      assertThat(Span.current()).isSameAs(firstSpan);
      interceptor.afterRecord(first, null);
      assertThat(Context.current()).isSameAs(parentContext);

      interceptor.intercept(second, null);
      Span secondSpan = Span.current();
      interceptor.success(second, null);
      assertThat(Span.current()).isSameAs(secondSpan);
      interceptor.afterRecord(second, null);
      assertThat(Context.current()).isSameAs(parentContext);
    } finally {
      interceptor.clearThreadState(null);
    }

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> assertRecordSpan(span, first, error).hasNoParent()),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> assertRecordSpan(span, second, null).hasNoParent()));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void decoratedRecordCompletionCanReenterTheSameInterceptor(boolean failOuter) {
    ConsumerRecord<String, String> outer = new ConsumerRecord<>("orders", 0, 1, "outer", "value");
    ConsumerRecord<String, String> inner = new ConsumerRecord<>("orders", 0, 2, "inner", "value");
    Context parentContext = Context.current();
    KafkaConsumerContextUtil.set(
        inner, KafkaConsumerContextUtil.create(parentContext, null, null, null));
    RecordInterceptor<String, String> decorated = mock();
    when(decorated.intercept(any(), isNull())).thenAnswer(invocation -> invocation.getArgument(0));
    RecordInterceptor<String, String> interceptor = telemetry.createRecordInterceptor(decorated);
    IllegalStateException error = new IllegalStateException("failed callback");
    AtomicReference<Span> outerSpan = new AtomicReference<>();

    if (failOuter) {
      doAnswer(
              invocation -> {
                interceptor.intercept(inner, null);
                interceptor.success(inner, null);
                assertThat(Span.current()).isSameAs(outerSpan.get());
                return null;
              })
          .when(decorated)
          .failure(eq(outer), eq(error), isNull());
    } else {
      doAnswer(
              invocation -> {
                interceptor.intercept(inner, null);
                interceptor.failure(inner, error, null);
                assertThat(Span.current()).isSameAs(outerSpan.get());
                return null;
              })
          .when(decorated)
          .success(eq(outer), isNull());
    }

    interceptor.intercept(outer, null);
    outerSpan.set(Span.current());
    if (failOuter) {
      interceptor.failure(outer, error, null);
    } else {
      interceptor.success(outer, null);
    }
    assertThat(Context.current()).isSameAs(parentContext);

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> assertRecordSpan(span, outer, failOuter ? error : null).hasNoParent()),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> assertRecordSpan(span, inner, failOuter ? null : error).hasNoParent()));
  }

  @Test
  void replacementRecordCompletesTheOriginalAttempt() {
    ConsumerRecord<String, String> original =
        new ConsumerRecord<>("orders", 0, 1, "original", "value");
    ConsumerRecord<String, String> replacement =
        new ConsumerRecord<>("orders", 0, 1, "replacement", "value");
    RecordInterceptor<String, String> decorated = mock();
    when(decorated.intercept(original, null)).thenReturn(replacement);
    RecordInterceptor<String, String> interceptor = telemetry.createRecordInterceptor(decorated);
    Context parentContext = Context.current();

    assertThat(interceptor.intercept(original, null)).isSameAs(replacement);
    interceptor.success(replacement, null);
    assertThat(Context.current()).isSameAs(parentContext);
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> assertRecordSpan(span, original, null).hasNoParent()));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void decoratedRecordInterceptNullOrThrowCleansUpBeforeNextRecord(boolean throwFromIntercept) {
    ConsumerRecord<String, String> first = new ConsumerRecord<>("orders", 0, 1, "first", "value");
    ConsumerRecord<String, String> second = new ConsumerRecord<>("orders", 0, 2, "second", "value");
    IllegalStateException error = new IllegalStateException("decorated intercept");
    RecordInterceptor<String, String> decorated = mock();
    when(decorated.intercept(second, null)).thenReturn(second);
    if (throwFromIntercept) {
      when(decorated.intercept(first, null)).thenThrow(error);
    }
    RecordInterceptor<String, String> interceptor = telemetry.createRecordInterceptor(decorated);
    Context parentContext = Context.current();

    if (throwFromIntercept) {
      assertThatThrownBy(() -> interceptor.intercept(first, null)).isSameAs(error);
    } else {
      assertThat(interceptor.intercept(first, null)).isNull();
    }
    assertThat(Context.current()).isSameAs(parentContext);
    interceptor.intercept(second, null);
    interceptor.success(second, null);
    assertThat(Context.current()).isSameAs(parentContext);

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                assertRecordSpan(span, first, throwFromIntercept ? error : null).hasNoParent()),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> assertRecordSpan(span, second, null).hasNoParent()));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void decoratedBatchCompletionCanReenterTheSameInterceptor(boolean failOuter) {
    ConsumerRecords<String, String> outer =
        records(new ConsumerRecord<>("orders", 0, 1, "outer", "value"));
    ConsumerRecords<String, String> inner =
        records(new ConsumerRecord<>("orders", 0, 2, "inner", "value"));
    Context parentContext = Context.current();
    KafkaConsumerContextUtil.set(
        inner, KafkaConsumerContextUtil.create(parentContext, null, null, null));
    BatchInterceptor<String, String> decorated = mock();
    when(decorated.intercept(any(), isNull())).thenAnswer(invocation -> invocation.getArgument(0));
    BatchInterceptor<String, String> interceptor = telemetry.createBatchInterceptor(decorated);
    IllegalStateException error = new IllegalStateException("failed callback");
    AtomicReference<Span> outerSpan = new AtomicReference<>();

    if (failOuter) {
      doAnswer(
              invocation -> {
                interceptor.intercept(inner, null);
                interceptor.success(inner, null);
                assertThat(Span.current()).isSameAs(outerSpan.get());
                return null;
              })
          .when(decorated)
          .failure(eq(outer), eq(error), isNull());
    } else {
      doAnswer(
              invocation -> {
                interceptor.intercept(inner, null);
                interceptor.failure(inner, error, null);
                assertThat(Span.current()).isSameAs(outerSpan.get());
                return null;
              })
          .when(decorated)
          .success(eq(outer), isNull());
    }

    interceptor.intercept(outer, null);
    outerSpan.set(Span.current());
    if (failOuter) {
      interceptor.failure(outer, error, null);
    } else {
      interceptor.success(outer, null);
    }
    assertThat(Context.current()).isSameAs(parentContext);

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> assertBatchSpan(span, 1, "0", failOuter ? error : null).hasNoParent()),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> assertBatchSpan(span, 1, "0", failOuter ? null : error).hasNoParent()));
  }

  @SuppressWarnings("removal")
  @Test
  void distinctBatchesWithSharedRecordsPreserveCardinalityAndCreationLinks() {
    ConsumerRecord<String, String> first = record(0, 1, "first", FIRST_CREATION);
    ConsumerRecord<String, String> second = record(1, 2, "second", SECOND_CREATION);
    Map<TopicPartition, List<ConsumerRecord<String, String>>> partitions = new LinkedHashMap<>();
    partitions.put(new TopicPartition("orders", 0), singletonList(first));
    partitions.put(new TopicPartition("orders", 1), singletonList(second));
    ConsumerRecords<String, String> batch = records(partitions);
    ConsumerRecords<String, String> anotherBatch = records(partitions);
    RecordInterceptor<String, String> recordInterceptor = telemetry.createRecordInterceptor();
    BatchInterceptor<String, String> batchInterceptor = telemetry.createBatchInterceptor();
    IllegalStateException error = new IllegalStateException("first batch attempt");

    testing.runWithSpan(
        "parent",
        () -> {
          Context parentContext = Context.current();
          recordInterceptor.intercept(first, null);
          recordInterceptor.success(first, null);
          assertThat(Context.current()).isSameAs(parentContext);
          batchInterceptor.intercept(batch, null);
          batchInterceptor.failure(batch, error, null);
          assertThat(Context.current()).isSameAs(parentContext);
          batchInterceptor.intercept(anotherBatch, null);
          batchInterceptor.success(anotherBatch, null);
          assertThat(Context.current()).isSameAs(parentContext);
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasNoParent(),
            span ->
                assertRecordSpan(span, first, null)
                    .hasParent(trace.getSpan(0))
                    .hasLinks(LinkData.create(FIRST_CREATION)),
            span ->
                assertBatchSpan(span, 2, null, error)
                    .hasParent(trace.getSpan(0))
                    .hasLinks(batchLinks()),
            span ->
                assertBatchSpan(span, 2, null, null)
                    .hasParent(trace.getSpan(0))
                    .hasLinks(batchLinks())));
    assertProcessDurationMetrics(testing, INSTRUMENTATION_NAME, "orders", null, null, 1, null);
  }

  @Test
  void retryOfSameBatchDoesNotCreateAnotherProcessSpan() {
    ConsumerRecords<String, String> batch =
        records(new ConsumerRecord<>("orders", 0, 1, "first", "value"));
    ConsumerRecords<String, String> independent =
        records(new ConsumerRecord<>("orders", 0, 2, "second", "value"));
    BatchInterceptor<String, String> interceptor = telemetry.createBatchInterceptor();
    IllegalStateException error = new IllegalStateException("first attempt");
    Context parentContext = Context.current();

    interceptor.intercept(batch, null);
    interceptor.failure(batch, error, null);
    assertThat(Context.current()).isSameAs(parentContext);
    interceptor.intercept(batch, null);
    interceptor.success(batch, null);
    assertThat(Context.current()).isSameAs(parentContext);
    interceptor.intercept(independent, null);
    interceptor.success(independent, null);
    assertThat(Context.current()).isSameAs(parentContext);

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> assertBatchSpan(span, 1, "0", error).hasNoParent()),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> assertBatchSpan(span, 1, "0", null).hasNoParent()));
    assertProcessMetricPointCounts(testing, INSTRUMENTATION_NAME, 2);
  }

  @Test
  void distinctRecordInterceptorsDoNotConsumeEachOthersCallbackState() {
    RecordInterceptor<String, String> firstInterceptor = telemetry.createRecordInterceptor();
    RecordInterceptor<String, String> secondInterceptor = telemetry.createRecordInterceptor();
    ConsumerRecord<String, String> first = new ConsumerRecord<>("orders", 0, 1, "first", "value");
    ConsumerRecord<String, String> second = new ConsumerRecord<>("orders", 0, 2, "second", "value");
    Context parentContext = Context.current();

    firstInterceptor.intercept(first, null);
    Span firstSpan = Span.current();
    secondInterceptor.intercept(second, null);
    secondInterceptor.success(second, null);
    assertThat(Span.current()).isSameAs(firstSpan);
    firstInterceptor.success(first, null);
    assertThat(Context.current()).isSameAs(parentContext);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span -> assertRecordSpan(span, first, null).hasNoParent()));
  }

  @Test
  void distinctBatchInterceptorsDoNotConsumeEachOthersCallbackState() {
    BatchInterceptor<String, String> firstInterceptor = telemetry.createBatchInterceptor();
    BatchInterceptor<String, String> secondInterceptor = telemetry.createBatchInterceptor();
    ConsumerRecords<String, String> first =
        records(new ConsumerRecord<>("orders", 0, 1, "first", "value"));
    ConsumerRecords<String, String> second =
        records(new ConsumerRecord<>("orders", 0, 2, "second", "value"));
    Context parentContext = Context.current();

    firstInterceptor.intercept(first, null);
    Span firstSpan = Span.current();
    secondInterceptor.intercept(second, null);
    secondInterceptor.success(second, null);
    assertThat(Span.current()).isSameAs(firstSpan);
    firstInterceptor.success(first, null);
    assertThat(Context.current()).isSameAs(parentContext);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span -> assertBatchSpan(span, 1, "0", null).hasNoParent()));
  }

  private static SpanDataAssert assertRecordSpan(
      SpanDataAssert span, ConsumerRecord<String, String> record, Throwable error) {
    return span.hasName("process orders")
        .hasKind(SpanKind.CONSUMER)
        .hasStatus(error == null ? StatusData.unset() : StatusData.error())
        .hasAttributesSatisfyingExactly(
            equalTo(stringKey("messaging.system.name"), "kafka"),
            equalTo(MESSAGING_DESTINATION_NAME, "orders"),
            equalTo(MESSAGING_DESTINATION_PARTITION_ID, Integer.toString(record.partition())),
            equalTo(stringKey("kafka.message.key"), record.key()),
            equalTo(longKey("kafka.offset"), record.offset()),
            equalTo(MESSAGING_OPERATION_NAME, "process"),
            equalTo(MESSAGING_OPERATION_TYPE, "process"),
            equalTo(ERROR_TYPE, error != null ? error.getClass().getName() : null));
  }

  private static SpanDataAssert assertBatchSpan(
      SpanDataAssert span, int count, String partition, Throwable error) {
    return span.hasName("process orders")
        .hasKind(SpanKind.CONSUMER)
        .hasStatus(error == null ? StatusData.unset() : StatusData.error())
        .hasAttributesSatisfyingExactly(
            equalTo(stringKey("messaging.system.name"), "kafka"),
            equalTo(MESSAGING_DESTINATION_NAME, "orders"),
            equalTo(MESSAGING_DESTINATION_PARTITION_ID, partition),
            equalTo(MESSAGING_OPERATION_NAME, "process"),
            equalTo(MESSAGING_OPERATION_TYPE, "process"),
            equalTo(MESSAGING_BATCH_MESSAGE_COUNT, count),
            equalTo(ERROR_TYPE, error != null ? error.getClass().getName() : null));
  }

  private static LinkData[] batchLinks() {
    return new LinkData[] {
      LinkData.create(
          FIRST_CREATION,
          Attributes.of(
              MESSAGING_DESTINATION_PARTITION_ID,
              "0",
              longKey("kafka.offset"),
              1L,
              stringKey("kafka.message.key"),
              "first")),
      LinkData.create(
          SECOND_CREATION,
          Attributes.of(
              MESSAGING_DESTINATION_PARTITION_ID,
              "1",
              longKey("kafka.offset"),
              2L,
              stringKey("kafka.message.key"),
              "second"))
    };
  }

  private static ConsumerRecords<String, String> records(ConsumerRecord<String, String> record) {
    return records(
        singletonMap(
            new TopicPartition(record.topic(), record.partition()), singletonList(record)));
  }

  @SuppressWarnings("removal")
  private static <K, V> ConsumerRecords<K, V> records(
      Map<TopicPartition, List<ConsumerRecord<K, V>>> recordsByPartition) {
    return new ConsumerRecords<>(recordsByPartition);
  }

  private static ConsumerRecord<String, String> record(
      int partition, long offset, String key, SpanContext creationContext) {
    ConsumerRecord<String, String> record =
        new ConsumerRecord<>("orders", partition, offset, key, "value");
    W3CTraceContextPropagator.getInstance()
        .inject(
            Context.root().with(Span.wrap(creationContext)),
            record,
            (carrier, name, value) -> carrier.headers().add(name, value.getBytes(UTF_8)));
    return record;
  }
}
