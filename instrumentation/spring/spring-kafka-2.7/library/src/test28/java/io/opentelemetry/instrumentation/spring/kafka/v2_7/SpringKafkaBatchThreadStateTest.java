/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.kafka.v2_7;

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
import static java.util.Collections.singletonList;
import static java.util.Collections.singletonMap;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaConsumerContextUtil;
import io.opentelemetry.instrumentation.test.utils.GcUtils;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.SpanDataAssert;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.lang.ref.WeakReference;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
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

@SuppressWarnings({"deprecation", "unchecked"}) // deprecated semconv and generic interceptor mocks
class SpringKafkaBatchThreadStateTest {

  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.spring-kafka-2.7";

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

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void filteredFirstNestedClearDoesNotConsumeEnclosingCandidate(boolean sameConsumer) {
    Consumer<String, String> outerConsumer = mock();
    Consumer<String, String> innerConsumer = sameConsumer ? outerConsumer : mock();
    ConsumerRecords<String, String> outer =
        records(new ConsumerRecord<>("orders", 0, 1, "outer", "value"));
    ConsumerRecords<String, String> filtered =
        records(new ConsumerRecord<>("orders", 1, 2, "filtered", "value"));
    BatchInterceptor<String, String> filter = (recs, consumer) -> recs == filtered ? null : recs;
    BatchInterceptor<String, String> decorated = mock();
    when(decorated.intercept(any(), any())).thenAnswer(invocation -> invocation.getArgument(0));
    BatchInterceptor<String, String> interceptor =
        new CompositeBatchInterceptor<>(filter, telemetry.createBatchInterceptor(decorated));
    Context parent = Context.current();
    AtomicReference<Span> outerSpan = new AtomicReference<>();
    AtomicBoolean clearForwarded = new AtomicBoolean();
    doAnswer(
            invocation -> {
              clearForwarded.set(true);
              return null;
            })
        .when(decorated)
        .clearThreadState(any());

    when(decorated.intercept(outer, outerConsumer))
        .thenAnswer(invocation -> {
          Context outerContext = Context.current();
          outerSpan.set(Span.current());
          assertThat(interceptor.intercept(filtered, innerConsumer)).isNull();
          interceptor.clearThreadState(innerConsumer);
          testing
              .getOpenTelemetry()
              .getTracer("test")
              .spanBuilder("callback-child")
              .startSpan()
              .end();
          assertThat(Context.current()).isSameAs(outerContext);
          assertThat(outerSpan.get().isRecording()).isTrue();
          return outer;
        });

    IllegalStateException error = new IllegalStateException("outer failed");
    interceptor.setupThreadState(outerConsumer);
    interceptor.intercept(outer, outerConsumer);
    interceptor.failure(outer, error, outerConsumer);

    assertThat(Context.current()).isSameAs(parent);
    interceptor.clearThreadState(outerConsumer);
    assertThat(Context.current()).isSameAs(parent);
    interceptor.clearThreadState(outerConsumer);
    assertThat(Context.current()).isSameAs(parent);
    assertThat(clearForwarded).isTrue();
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> assertBatchSpan(span, 1, "0", error).hasNoParent(),
            span -> span.hasName("callback-child").hasParent(trace.getSpan(0))));
    assertProcessDurationMetrics(
        testing, INSTRUMENTATION_NAME, "orders", null, "0", 1, "java.lang.IllegalStateException");
  }

  @ParameterizedTest
  @CsvSource({
    "false,0,false,false",
    "false,1,false,true",
    "false,2,false,true",
    "false,2,true,true",
    "false,2,false,false",
    "true,0,false,false",
    "true,1,false,true",
    "true,2,false,true",
    "true,2,true,true",
    "true,2,false,false"
  })
  void compositeFilteredClearDoesNotConsumeEnclosingBatch(
      boolean wrapComposite, int filteredClears, boolean failOuter, boolean completeOuter) {
    Consumer<String, String> consumer = mock();
    ConsumerRecords<String, String> outer =
        records(new ConsumerRecord<>("orders", 0, 1, "outer", "value"));
    ConsumerRecords<String, String> nested =
        records(new ConsumerRecord<>("orders", 1, 2, "nested", "value"));
    ConsumerRecords<String, String> filtered =
        records(new ConsumerRecord<>("orders", 1, 3, "filtered", "value"));
    BatchInterceptor<String, String> filter = (recs, c) -> recs == filtered ? null : recs;
    Context parent = Context.current();
    KafkaConsumerContextUtil.set(nested, KafkaConsumerContextUtil.create(parent, null, null, null));
    AtomicReference<BatchInterceptor<String, String>> compositeRef = new AtomicReference<>();
    AtomicReference<Span> outerSpan = new AtomicReference<>();
    AtomicReference<Context> outerContext = new AtomicReference<>();
    BatchInterceptor<String, String> app =
        (recs, c) -> {
          if (recs == outer) {
            BatchInterceptor<String, String> composite = compositeRef.get();
            outerContext.set(Context.current());
            outerSpan.set(Span.current());
            if (wrapComposite && filteredClears > 0) {
              assertThat(composite.intercept(filtered, consumer)).isNull();
              composite.clearThreadState(consumer);
              assertThat(outerSpan.get().isRecording()).isTrue();
              assertThat(Context.current()).isSameAs(outerContext.get());
            }
            composite.setupThreadState(consumer);
            composite.intercept(nested, consumer);
            composite.success(nested, consumer);
            composite.clearThreadState(consumer);
            for (int filteredClear = 0; filteredClear < filteredClears; filteredClear++) {
              if (!wrapComposite) {
                composite.setupThreadState(consumer);
              }
              assertThat(composite.intercept(filtered, consumer)).isNull();
              composite.clearThreadState(consumer);
              assertThat(outerSpan.get().isRecording()).isTrue();
              assertThat(Context.current()).isSameAs(outerContext.get());
            }
            testing.runWithSpan("outer callback", () -> {});
          }
          return recs;
        };
    BatchInterceptor<String, String> interceptor =
        wrapComposite
            ? telemetry.createBatchInterceptor(new CompositeBatchInterceptor<>(filter, app))
            : new CompositeBatchInterceptor<>(filter, telemetry.createBatchInterceptor(), app);
    compositeRef.set(interceptor);
    IllegalStateException error = new IllegalStateException("outer failed");

    try {
      interceptor.setupThreadState(consumer);
      interceptor.intercept(outer, consumer);
      if (completeOuter) {
        if (failOuter) {
          interceptor.failure(outer, error, consumer);
        } else {
          interceptor.success(outer, consumer);
        }
      }
    } finally {
      interceptor.clearThreadState(consumer);
    }

    assertThat(Context.current()).isSameAs(parent);
    testing.waitAndAssertSortedTraces(
        Comparator.comparing(
            trace -> trace.get(0).getAttributes().get(MESSAGING_DESTINATION_PARTITION_ID)),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> assertBatchSpan(span, 1, "0", failOuter ? error : null).hasNoParent(),
                span -> span.hasName("outer callback").hasParent(trace.getSpan(0))),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> assertBatchSpan(span, 1, "1", null).hasNoParent()));
    assertProcessDurationMetrics(
        testing,
        INSTRUMENTATION_NAME,
        "orders",
        null,
        "0",
        1,
        failOuter ? "java.lang.IllegalStateException" : null);
    assertProcessDurationMetrics(testing, INSTRUMENTATION_NAME, "orders", null, "1", 1, null);
  }

  @Test
  void filteredFirstNestedClearPropagatesDelegateClearFailure() {
    Consumer<String, String> consumer = mock();
    ConsumerRecords<String, String> outer =
        records(new ConsumerRecord<>("orders", 0, 1, "outer", "value"));
    ConsumerRecords<String, String> filtered =
        records(new ConsumerRecord<>("orders", 1, 2, "filtered", "value"));
    BatchInterceptor<String, String> filter = (recs, c) -> recs == filtered ? null : recs;
    BatchInterceptor<String, String> decorated = mock();
    when(decorated.intercept(any(), any())).thenAnswer(invocation -> invocation.getArgument(0));
    BatchInterceptor<String, String> interceptor =
        new CompositeBatchInterceptor<>(filter, telemetry.createBatchInterceptor(decorated));
    Context parent = Context.current();
    AtomicReference<Span> outerSpan = new AtomicReference<>();
    IllegalStateException clearError = new IllegalStateException("delegate clear failed");
    AtomicInteger innerForwards = new AtomicInteger();
    AtomicInteger outerForwards = new AtomicInteger();
    AtomicBoolean innerClearing = new AtomicBoolean();
    doAnswer(
            invocation -> {
              if (innerClearing.get()) {
                innerForwards.incrementAndGet();
                throw clearError;
              }
              outerForwards.incrementAndGet();
              return null;
            })
        .when(decorated)
        .clearThreadState(any());

    when(decorated.intercept(outer, consumer))
        .thenAnswer(invocation -> {
          Context outerContext = Context.current();
          outerSpan.set(Span.current());
          assertThat(interceptor.intercept(filtered, consumer)).isNull();
          innerClearing.set(true);
          try {
            assertThatThrownBy(() -> interceptor.clearThreadState(consumer)).isSameAs(clearError);
          } finally {
            innerClearing.set(false);
          }
          assertThat(Context.current()).isSameAs(outerContext);
          assertThat(outerSpan.get().isRecording()).isTrue();
          return outer;
        });

    IllegalStateException error = new IllegalStateException("outer failed");
    interceptor.setupThreadState(consumer);
    interceptor.intercept(outer, consumer);
    interceptor.failure(outer, error, consumer);

    assertThat(Context.current()).isSameAs(parent);
    interceptor.clearThreadState(consumer);
    assertThat(Context.current()).isSameAs(parent);
    interceptor.clearThreadState(consumer);
    assertThat(Context.current()).isSameAs(parent);
    assertThat(innerForwards).hasValue(1);
    assertThat(outerForwards).hasValue(2);
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> assertBatchSpan(span, 1, "0", error).hasNoParent()));
    assertProcessDurationMetrics(
        testing, INSTRUMENTATION_NAME, "orders", null, "0", 1, "java.lang.IllegalStateException");
  }

  @Test
  void clearThreadStateEndsUnfinishedSingleBatch() {
    BatchInterceptor<String, String> interceptor = telemetry.createBatchInterceptor();
    ConsumerRecords<String, String> records =
        records(new ConsumerRecord<>("orders", 0, 1, "key", "value"));
    Context parent = Context.current();

    interceptor.setupThreadState(null);
    interceptor.intercept(records, null);
    interceptor.clearThreadState(null);

    assertThat(Context.current()).isSameAs(parent);
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span -> assertBatchSpan(span, 1, "0", null).hasNoParent()));
  }

  @Test
  void clearedUnfinishedBatchCanBeReprocessed() {
    BatchInterceptor<String, String> interceptor = telemetry.createBatchInterceptor();
    ConsumerRecords<String, String> records =
        records(new ConsumerRecord<>("orders", 0, 1, "key", "value"));
    Context parent = Context.current();

    interceptor.setupThreadState(null);
    interceptor.intercept(records, null);
    interceptor.clearThreadState(null);

    interceptor.setupThreadState(null);
    assertThat(interceptor.intercept(records, null)).isSameAs(records);
    interceptor.success(records, null);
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
  @ValueSource(booleans = {false, true})
  void filteredNestedClearKeepsOuterFailureAndParentsCallbackSpan(boolean sameConsumer) {
    Consumer<String, String> outerConsumer = mock();
    Consumer<String, String> innerConsumer = sameConsumer ? outerConsumer : mock();
    ConsumerRecords<String, String> outer =
        records(new ConsumerRecord<>("orders", 0, 1, "outer", "value"));
    ConsumerRecords<String, String> inner =
        records(new ConsumerRecord<>("orders", 0, 2, "inner", "value"));
    ConsumerRecords<String, String> filtered =
        records(new ConsumerRecord<>("orders", 1, 3, "filtered", "value"));
    BatchInterceptor<String, String> filter = (recs, consumer) -> recs == filtered ? null : recs;
    BatchInterceptor<String, String> decorated = mock();
    when(decorated.intercept(any(), any())).thenAnswer(invocation -> invocation.getArgument(0));
    BatchInterceptor<String, String> interceptor =
        new CompositeBatchInterceptor<>(filter, telemetry.createBatchInterceptor(decorated));
    Context parent = Context.current();
    KafkaConsumerContextUtil.set(inner, KafkaConsumerContextUtil.create(parent, null, null, null));
    IllegalStateException error = new IllegalStateException("outer failed");
    AtomicReference<Span> outerSpan = new AtomicReference<>();

    when(decorated.intercept(outer, outerConsumer))
        .thenAnswer(invocation -> {
          Context outerContext = Context.current();
          outerSpan.set(Span.current());
          interceptor.setupThreadState(innerConsumer);
          interceptor.intercept(inner, innerConsumer);
          interceptor.success(inner, innerConsumer);
          interceptor.clearThreadState(innerConsumer);
          assertThat(interceptor.intercept(filtered, innerConsumer)).isNull();
          interceptor.clearThreadState(innerConsumer);
          assertThat(Context.current()).isSameAs(outerContext);
          assertThat(outerSpan.get().isRecording()).isTrue();
          Span child =
              testing
                  .getOpenTelemetry()
                  .getTracer("test")
                  .spanBuilder("callback-child")
                  .startSpan();
          child.end();
          assertThat(Context.current()).isSameAs(outerContext);
          return outer;
        });

    interceptor.intercept(outer, outerConsumer);
    interceptor.failure(outer, error, outerConsumer);
    assertThat(Context.current()).isSameAs(parent);
    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> assertBatchSpan(span, 1, "0", error).hasNoParent(),
                span -> span.hasName("callback-child").hasParent(trace.getSpan(0))),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> assertBatchSpan(span, 1, "0", null).hasNoParent()));
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void deferredCompletedBatchIsSkippedAsCheckpointWhenDelegateReentersSetup(boolean shareConsumer) {
    Consumer<String, String> outerConsumer = mock();
    Consumer<String, String> innerConsumer = shareConsumer ? outerConsumer : mock();
    ConsumerRecords<String, String> outer =
        records(new ConsumerRecord<>("orders", 0, 1, "outer", "value"));
    ConsumerRecords<String, String> batchA =
        records(new ConsumerRecord<>("orders", 1, 2, "a", "value"));
    ConsumerRecords<String, String> batchB =
        records(new ConsumerRecord<>("orders", 2, 3, "b", "value"));
    Context parent = Context.current();
    KafkaConsumerContextUtil.set(batchA, KafkaConsumerContextUtil.create(parent, null, null, null));
    KafkaConsumerContextUtil.set(batchB, KafkaConsumerContextUtil.create(parent, null, null, null));

    BatchInterceptor<String, String> decorated = mock();
    when(decorated.intercept(any(), any())).thenAnswer(invocation -> invocation.getArgument(0));

    AtomicReference<Span> outerSpan = new AtomicReference<>();
    AtomicReference<Context> outerContext = new AtomicReference<>();
    AtomicReference<Scope> delegateScope = new AtomicReference<>();
    AtomicReference<BatchInterceptor<String, String>> compositeRef = new AtomicReference<>();
    AtomicInteger openedScopes = new AtomicInteger();
    AtomicInteger closedScopes = new AtomicInteger();

    // Holds one delegate scope open across A's completion so A is completed but deferred. Its
    // clearThreadState reenters the composite setup for the next sub-batch while that scope is
    // still current, so the deferred A is captured as the checkpoint of a nested poll state.
    BatchInterceptor<String, String> scopeDelegate =
        new BatchInterceptor<String, String>() {
          @Override
          public ConsumerRecords<String, String> intercept(
              ConsumerRecords<String, String> recs, Consumer<String, String> consumer) {
            if (recs == batchA) {
              delegateScope.set(
                  Context.current().with(ContextKey.named("delegate"), true).makeCurrent());
              openedScopes.incrementAndGet();
            }
            return recs;
          }

          @Override
          public void clearThreadState(Consumer<?, ?> consumer) {
            Scope scope = delegateScope.get();
            if (scope != null) {
              // Synchronously start the next sub-batch setup before releasing our scope; two
              // setup calls capture the same deferred A as checkpoint (multi-level checkpoint).
              compositeRef.get().setupThreadState(innerConsumer);
              compositeRef.get().setupThreadState(innerConsumer);
              scope.close();
              delegateScope.set(null);
              closedScopes.incrementAndGet();
            }
          }
        };

    BatchInterceptor<String, String> interceptor =
        new CompositeBatchInterceptor<>(telemetry.createBatchInterceptor(decorated), scopeDelegate);
    compositeRef.set(interceptor);

    when(decorated.intercept(outer, outerConsumer))
        .thenAnswer(invocation -> {
          outerContext.set(Context.current());
          outerSpan.set(Span.current());
          // A completes but stays deferred because the scope delegate still holds its scope.
          interceptor.setupThreadState(innerConsumer);
          interceptor.intercept(batchA, innerConsumer);
          interceptor.success(batchA, innerConsumer);
          // A.clear: interceptor clear defers, delegate clear reenters setup and drops scope.
          interceptor.clearThreadState(innerConsumer);
          // B.intercept now pops the deferred A and the B batch completes normally.
          interceptor.intercept(batchB, innerConsumer);
          interceptor.success(batchB, innerConsumer);
          // B.clear resolves the stale (popped) A checkpoint; it must not end the outer batch.
          interceptor.clearThreadState(innerConsumer);

          assertThat(outerSpan.get().isRecording()).isTrue();
          assertThat(Context.current()).isSameAs(outerContext.get());
          // Naturally inherits the outer batch context, no manual parent or makeCurrent.
          testing.runWithSpan("outer callback", () -> {});
          assertThat(Context.current()).isSameAs(outerContext.get());
          return outer;
        });

    interceptor.setupThreadState(outerConsumer);
    interceptor.intercept(outer, outerConsumer);
    IllegalStateException error = new IllegalStateException("outer failed");
    interceptor.failure(outer, error, outerConsumer);
    // Re-running the clear after the decorated clear must stay inert (second cleanup phase).
    interceptor.clearThreadState(innerConsumer);
    interceptor.clearThreadState(outerConsumer);
    assertThat(Context.current()).isSameAs(parent);

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> assertBatchSpan(span, 1, "0", error).hasNoParent(),
                span -> span.hasName("outer callback").hasParent(trace.getSpan(0))),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> assertBatchSpan(span, 1, "1", null).hasNoParent()),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> assertBatchSpan(span, 1, "2", null).hasNoParent()));
    assertProcessDurationMetrics(
        testing, INSTRUMENTATION_NAME, "orders", null, "0", 1, "java.lang.IllegalStateException");
    assertProcessDurationMetrics(testing, INSTRUMENTATION_NAME, "orders", null, "1", 1, null);
    assertProcessDurationMetrics(testing, INSTRUMENTATION_NAME, "orders", null, "2", 1, null);
    assertThat(openedScopes.get()).isEqualTo(1);
    assertThat(closedScopes.get()).isEqualTo(1);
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
}
