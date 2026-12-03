/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kafkaclients.v0_11;

import static io.opentelemetry.javaagent.bootstrap.kafka.KafkaClientsConsumerProcessTracing.processSpanSuppression;
import static java.util.Arrays.asList;
import static java.util.Collections.singletonMap;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.internal.Timer;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaConsumerContextUtil;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaInstrumenterFactory;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaProcessRequest;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaReceiveRequest;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.TracingIterable;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.TracingIterator;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.TracingList;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.util.Iterator;
import java.util.List;
import java.util.ListIterator;
import java.util.Spliterator;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.clients.consumer.OffsetResetStrategy;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class KafkaConsumerBatchSelectionTest {

  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  private final KafkaInstrumenterFactory factory =
      new KafkaInstrumenterFactory(
              testing.getOpenTelemetry(), "io.opentelemetry.kafka-clients-0.11")
          .setMessagingReceiveTelemetryEnabled(false);

  @Test
  void iteratorCreatedBeforePollStateObservesLaterSelection() {
    ConsumerRecords<String, String> records = records(record(0));
    Iterator<ConsumerRecord<String, String>> iterator = iterator(records);
    KafkaProcessingOwnershipUtil.recordPoll(records);
    KafkaProcessingOwnershipUtil.markProcessingOwnedOutsideKafkaClient(records);

    assertThat(iterator.next().offset()).isZero();
    assertThat(iterator.hasNext()).isFalse();
    assertThat(testing.spans()).isEmpty();
  }

  @Test
  void partialBatchAndCopiedRecordSelectOnlyTheirDelivery() {
    ConsumerRecord<String, String> selected = record(0);
    ConsumerRecord<String, String> unrelated = record(1);
    ConsumerRecords<String, String> records = records(selected, unrelated);
    KafkaProcessingOwnershipUtil.recordPoll(records);
    Iterator<ConsumerRecord<String, String>> iterator = iterator(records);
    ConsumerRecord<String, String> copy = record(0);
    KafkaConsumerContextUtil.copy(selected, copy);
    KafkaProcessingOwnershipUtil.markProcessingOwnedOutsideKafkaClient(records(copy));

    assertThat(iterator.next()).isSameAs(selected);
    assertThat(Span.current().getSpanContext().isValid()).isFalse();
    assertThat(iterator.next()).isSameAs(unrelated);
    assertThat(Span.current().getSpanContext().isValid()).isTrue();
    assertThat(iterator.hasNext()).isFalse();
    assertProcessSpans(1);
  }

  @Test
  void disabledFrameworkLeavesRawFallback() {
    ConsumerRecords<String, String> records = records(record(0), record(1));
    KafkaProcessingOwnershipUtil.recordPoll(records);

    Iterator<ConsumerRecord<String, String>> iterator = iterator(records);
    while (iterator.hasNext()) {
      iterator.next();
    }
    assertProcessSpans(2);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void suppressedPollLeavesIndependentBatchEligibleForDeferredProcessing(boolean anotherThread)
      throws InterruptedException, ExecutionException, TimeoutException {
    ConsumerRecords<String, String> frameworkRecords = records(record(0));
    ConsumerRecords<String, String> independentRecords = records(record(1));
    Runnable process =
        () -> {
          Iterator<ConsumerRecord<String, String>> framework =
              ConsumerRecordsInstrumentation.IteratorAdvice.wrap(
                  frameworkRecords, frameworkRecords.iterator());
          assertThat(framework.next().offset()).isZero();
          assertThat(framework.hasNext()).isFalse();
          assertThat(testing.spans()).isEmpty();

          Iterator<ConsumerRecord<String, String>> independent =
              ConsumerRecordsInstrumentation.IteratorAdvice.wrap(
                  independentRecords, independentRecords.iterator());
          assertThat(independent.next().offset()).isEqualTo(1);
          assertThat(independent.hasNext()).isFalse();
        };

    try (MockConsumer<String, String> consumer = new MockConsumer<>(OffsetResetStrategy.EARLIEST)) {
      boolean suppressionAcquired = processSpanSuppression().tryAcquire();
      try {
        KafkaConsumerInstrumentation.PollAdvice.onExit(
            KafkaConsumerInstrumentation.PollAdvice.onEnter(), consumer, frameworkRecords, null);
        KafkaConsumerInstrumentation.PollAdvice.onExit(
            KafkaConsumerInstrumentation.PollAdvice.onEnter(), consumer, independentRecords, null);
        assertThat(processSpanSuppression().isActive()).isTrue();
        KafkaProcessingOwnershipUtil.markProcessingOwnedOutsideKafkaClient(frameworkRecords);
        if (anotherThread) {
          // The worker must not inherit the polling thread's still-active suppression.
          CompletableFuture.runAsync(process).get(10, SECONDS);
        }
      } finally {
        if (suppressionAcquired) {
          processSpanSuppression().release();
        }
      }
    }

    if (!anotherThread) {
      process.run();
    }
    assertThat(testing.spans()).extracting(SpanData::getName).containsExactly("process orders");
  }

  @Test
  void independentNestedPollRetainsParentAfterSuppressionEnds() {
    ConsumerRecords<String, String> frameworkRecords = records(record(0));
    ConsumerRecords<String, String> nestedRecords = records(record(1));
    boolean suppressionAcquired = processSpanSuppression().tryAcquire();
    assertThat(suppressionAcquired).isTrue();
    try (MockConsumer<String, String> consumer = new MockConsumer<>(OffsetResetStrategy.EARLIEST)) {
      KafkaConsumerInstrumentation.PollAdvice.onExit(
          Timer.start(), consumer, frameworkRecords, null);
      KafkaProcessingOwnershipUtil.markProcessingOwnedOutsideKafkaClient(frameworkRecords);

      Instrumenter<KafkaReceiveRequest, Void> framework = factory.createBatchProcessInstrumenter();
      KafkaReceiveRequest request = KafkaReceiveRequest.create(frameworkRecords, consumer);
      Context context = framework.start(Context.current(), request);
      try (Scope ignored = context.makeCurrent()) {
        KafkaConsumerInstrumentation.PollAdvice.onExit(
            Timer.start(), consumer, nestedRecords, null);
        assertThat(processSpanSuppression().isActive()).isTrue();
      } finally {
        framework.end(context, request, null, null);
      }
    } finally {
      if (suppressionAcquired) {
        processSpanSuppression().release();
      }
    }

    Iterator<ConsumerRecord<String, String>> nested =
        ConsumerRecordsInstrumentation.IteratorAdvice.wrap(nestedRecords, nestedRecords.iterator());
    assertThat(nested.next().offset()).isEqualTo(1);
    assertThat(nested.hasNext()).isFalse();
    Iterator<ConsumerRecord<String, String>> framework =
        ConsumerRecordsInstrumentation.IteratorAdvice.wrap(
            frameworkRecords, frameworkRecords.iterator());
    assertThat(framework.next().offset()).isZero();
    assertThat(framework.hasNext()).isFalse();

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("process orders").hasKind(SpanKind.CONSUMER).hasNoParent(),
            span ->
                span.hasName("process orders")
                    .hasKind(SpanKind.CONSUMER)
                    .hasParent(trace.getSpan(0))));
  }

  @Test
  void rawBatchInsideFrameworkProcessScopeIsSuppressed() {
    ConsumerRecords<String, String> frameworkRecords = records(record(0));
    KafkaProcessingOwnershipUtil.recordPoll(frameworkRecords);
    Iterator<ConsumerRecord<String, String>> earlyIterator = iterator(frameworkRecords);
    KafkaProcessingOwnershipUtil.markProcessingOwnedOutsideKafkaClient(frameworkRecords);
    Instrumenter<KafkaReceiveRequest, Void> framework = factory.createBatchProcessInstrumenter();
    KafkaReceiveRequest request =
        KafkaReceiveRequest.create(frameworkRecords, "group", "client", null);
    Context context = framework.start(Context.current(), request);
    try (Scope ignored = context.makeCurrent()) {
      ConsumerRecords<String, String> nestedRecords = records(record(1));
      KafkaProcessingOwnershipUtil.recordPoll(nestedRecords);
      Iterator<ConsumerRecord<String, String>> nested = iterator(nestedRecords);
      nested.next();
      assertThat(nested.hasNext()).isFalse();
      assertThat(Span.current()).isSameAs(Span.fromContext(context));
      earlyIterator.next();
      assertThat(earlyIterator.hasNext()).isFalse();
      assertThat(Span.current()).isSameAs(Span.fromContext(context));
    } finally {
      framework.end(context, request, null, null);
    }

    assertProcessSpans(1);
    assertThat(testing.spans())
        .singleElement()
        .satisfies(span ->
            assertThat(span.getSpanId())
                .isEqualTo(Span.fromContext(context).getSpanContext().getSpanId()));

    ConsumerRecords<String, String> independentRecords = records(record(2));
    KafkaProcessingOwnershipUtil.recordPoll(independentRecords);
    Iterator<ConsumerRecord<String, String>> independent = iterator(independentRecords);
    assertThat(independent.next().offset()).isEqualTo(2);
    assertThat(independent.hasNext()).isFalse();
    assertProcessSpans(2);
    assertThat(testing.spans())
        .allSatisfy(span ->
            assertThat(span.getParentSpanId())
                .isEqualTo(Span.getInvalid().getSpanContext().getSpanId()));
    assertThat(testing.metrics())
        .filteredOn(metric -> metric.getName().equals("messaging.process.duration"))
        .singleElement()
        .satisfies(metric ->
            assertThat(
                    metric.getHistogramData().getPoints().stream()
                        .mapToLong(point -> point.getCount())
                        .sum())
                .isEqualTo(2));
  }

  @Test
  void nestedProcessWithSameParentIsSuppressed() {
    Instrumenter<KafkaProcessRequest, Void> instrumenter =
        factory.createConsumerProcessInstrumenter();
    KafkaProcessRequest outerRequest =
        KafkaProcessRequest.create(record(0), "group", "client", null);
    Context outerContext = instrumenter.start(Context.current(), outerRequest);
    try (Scope ignored = outerContext.makeCurrent()) {
      Iterator<ConsumerRecord<String, String>> nested =
          TracingIterator.wrap(
              records(record(1)).iterator(),
              instrumenter,
              () -> true,
              KafkaConsumerContextUtil.create(outerContext, "group", "client", null));
      assertThat(nested.next().offset()).isEqualTo(1);
      assertThat(nested.hasNext()).isFalse();
      assertThat(Span.current()).isSameAs(Span.fromContext(outerContext));
    } finally {
      instrumenter.end(outerContext, outerRequest, null, null);
    }
    assertProcessSpans(1);
  }

  @Test
  void abandonedIteratorDoesNotSuppressIndependentBatchWithOwnParent() {
    ConsumerRecords<String, String> firstRecords = records(record(0));
    KafkaProcessingOwnershipUtil.recordPoll(firstRecords);
    Iterator<ConsumerRecord<String, String>> first = iterator(firstRecords);
    first.next();
    Span firstSpan = Span.current();

    ConsumerRecords<String, String> secondRecords = records(record(1));
    KafkaProcessingOwnershipUtil.recordPoll(secondRecords);
    Iterator<ConsumerRecord<String, String>> second =
        TracingIterator.wrap(
            secondRecords.iterator(),
            factory.createConsumerProcessInstrumenter(),
            KafkaProcessingOwnershipUtil.rawProcessingEligibility(secondRecords, () -> true),
            KafkaConsumerContextUtil.create(Context.root(), "group", "client", null));
    assertThat(second.next().offset()).isEqualTo(1);
    assertThat(second.hasNext()).isFalse();
    assertThat(Span.current()).isSameAs(firstSpan);
    assertThat(first.hasNext()).isFalse();
    assertProcessSpans(2);
    assertThat(testing.spans())
        .allSatisfy(span ->
            assertThat(span.getParentSpanId())
                .isEqualTo(Span.getInvalid().getSpanContext().getSpanId()));
  }

  @Test
  void abandonedIteratorDoesNotSuppressIndependentBatchWithoutReceive() {
    ConsumerRecords<String, String> firstRecords = records(record(0));
    KafkaProcessingOwnershipUtil.recordPoll(firstRecords);
    Iterator<ConsumerRecord<String, String>> first = iterator(firstRecords);
    assertThat(first.next().offset()).isZero();
    Span firstSpan = Span.current();

    ConsumerRecords<String, String> secondRecords = records(record(1));
    KafkaProcessingOwnershipUtil.recordPoll(secondRecords);
    Iterator<ConsumerRecord<String, String>> second = iterator(secondRecords);
    assertThat(second.next().offset()).isEqualTo(1);
    assertThat(Span.current()).isNotSameAs(firstSpan);
    assertThat(second.hasNext()).isFalse();
    assertThat(Span.current()).isSameAs(firstSpan);
    assertThat(first.hasNext()).isFalse();
    assertProcessSpans(2);
    assertThat(testing.spans())
        .allSatisfy(span ->
            assertThat(span.getParentSpanId())
                .isEqualTo(Span.getInvalid().getSpanContext().getSpanId()));
  }

  @Test
  void selectionOnAnotherThreadAffectsExistingIterator() throws InterruptedException {
    ConsumerRecords<String, String> records = records(record(0));
    KafkaProcessingOwnershipUtil.recordPoll(records);
    Iterator<ConsumerRecord<String, String>> iterator = iterator(records);
    Thread framework =
        new Thread(
            () -> KafkaProcessingOwnershipUtil.markProcessingOwnedOutsideKafkaClient(records));
    framework.start();
    framework.join();

    iterator.next();
    assertThat(iterator.hasNext()).isFalse();
    assertThat(testing.spans()).isEmpty();
  }

  @Test
  void newPollResetsSelectionOnReusedBatch() {
    ConsumerRecords<String, String> records = records(record(0));
    KafkaProcessingOwnershipUtil.recordPoll(records);
    KafkaProcessingOwnershipUtil.markProcessingOwnedOutsideKafkaClient(records);
    KafkaProcessingOwnershipUtil.recordPoll(records);

    Iterator<ConsumerRecord<String, String>> iterator = iterator(records);
    iterator.next();
    assertThat(iterator.hasNext()).isFalse();
    assertProcessSpans(1);
  }

  @Test
  void unconsumedIteratorDoesNotBlockOtherViews() {
    ConsumerRecords<String, String> records = records(record(0));
    KafkaProcessingOwnershipUtil.recordPoll(records);
    Iterator<ConsumerRecord<String, String>> unused = iterable(records).iterator();
    assertThat(unused.hasNext()).isTrue();
    List<ConsumerRecord<String, String>> partition = list(records);

    partition.forEach(record -> assertThat(Span.current().getSpanContext().isValid()).isTrue());
    ListIterator<ConsumerRecord<String, String>> subList = partition.subList(0, 1).listIterator();
    assertThat(subList.next().offset()).isZero();
    assertThat(subList.hasNext()).isFalse();
    assertProcessSpans(1);
  }

  @Test
  void subListTraversalStaysUntracedWhileRootListTraces() {
    ConsumerRecords<String, String> records = records(record(0), record(1));
    KafkaProcessingOwnershipUtil.recordPoll(records);
    List<ConsumerRecord<String, String>> list = list(records);
    List<ConsumerRecord<String, String>> subList = list.subList(0, 1);
    Iterator<ConsumerRecord<String, String>> subIterator = subList.iterator();
    assertThat(subIterator.next().offset()).isZero();
    assertThat(subIterator.hasNext()).isFalse();
    ListIterator<ConsumerRecord<String, String>> subListIterator = subList.listIterator();
    assertThat(subListIterator.next().offset()).isZero();
    assertThat(subListIterator.hasNext()).isFalse();
    subList.forEach(record -> assertThat(Span.current().getSpanContext().isValid()).isFalse());
    Spliterator<ConsumerRecord<String, String>> subSpliterator = subList.spliterator();
    assertThat(
            subSpliterator.tryAdvance(
                record -> assertThat(Span.current().getSpanContext().isValid()).isFalse()))
        .isTrue();
    assertThat(subSpliterator.tryAdvance(record -> {})).isFalse();
    assertThat(testing.spans()).isEmpty();
    assertThat(Span.current().getSpanContext().isValid()).isFalse();

    list.forEach(record -> assertThat(Span.current().getSpanContext().isValid()).isTrue());
    assertProcessSpans(2);
  }

  @Test
  void unusedListIteratorDoesNotBlockNextTraversal() {
    ConsumerRecords<String, String> records = records(record(0));
    KafkaProcessingOwnershipUtil.recordPoll(records);
    List<ConsumerRecord<String, String>> list = list(records);
    assertThat(list.listIterator().hasNext()).isTrue();

    Iterator<ConsumerRecord<String, String>> nextPass = list.iterator();
    assertThat(nextPass.next().offset()).isZero();
    assertThat(nextPass.hasNext()).isFalse();
    assertProcessSpans(1);
  }

  @Test
  void directIteratorAndPartitionListBothTrace() {
    ConsumerRecords<String, String> records = records(record(0));
    KafkaProcessingOwnershipUtil.recordPoll(records);
    Iterator<ConsumerRecord<String, String>> first = iterator(records);
    assertThat(first.hasNext()).isTrue();

    ListIterator<ConsumerRecord<String, String>> second = list(records).listIterator();
    assertThat(second.next().offset()).isZero();
    assertThat(second.hasNext()).isFalse();
    assertThat(first.next().offset()).isZero();
    assertThat(first.hasNext()).isFalse();
    assertProcessSpans(2);
  }

  @Test
  void topicAndPartitionForEachBothCloseSpans() {
    ConsumerRecords<String, String> records = records(record(0), record(1));
    KafkaProcessingOwnershipUtil.recordPoll(records);

    iterable(records)
        .forEach(record -> assertThat(Span.current().getSpanContext().isValid()).isTrue());
    list(records).forEach(record -> assertThat(Span.current().getSpanContext().isValid()).isTrue());

    assertProcessSpans(4);
  }

  @Test
  void subListSpliteratorDoesNotTraceOrBlockRootTraversal() {
    ConsumerRecords<String, String> records = records(record(0));
    KafkaProcessingOwnershipUtil.recordPoll(records);
    List<ConsumerRecord<String, String>> list = list(records);
    Spliterator<ConsumerRecord<String, String>> first = list.subList(0, 1).spliterator();
    assertThat(first.estimateSize()).isEqualTo(1);
    assertThat(
            first.tryAdvance(
                record -> assertThat(Span.current().getSpanContext().isValid()).isFalse()))
        .isTrue();
    assertThat(testing.spans()).isEmpty();

    Iterator<ConsumerRecord<String, String>> nextPass = list.iterator();
    assertThat(nextPass.next().offset()).isZero();
    assertThat(nextPass.hasNext()).isFalse();
    assertProcessSpans(1);
  }

  @Test
  void reverseListIteratorEndsForwardSpan() {
    ConsumerRecords<String, String> records = records(record(0));
    KafkaProcessingOwnershipUtil.recordPoll(records);
    ListIterator<ConsumerRecord<String, String>> iterator = list(records).listIterator();
    assertThat(iterator.next().offset()).isZero();
    assertThat(Span.current().getSpanContext().isValid()).isTrue();
    assertThat(iterator.previous().offset()).isZero();

    assertProcessSpans(1);
  }

  @Test
  void firstForEachClosesSpanOnThrowWithoutTracingLaterIterator() {
    ConsumerRecords<String, String> records = records(record(0), record(1));
    KafkaProcessingOwnershipUtil.recordPoll(records);
    List<ConsumerRecord<String, String>> list = list(records);

    assertThatThrownBy(() ->
            list.forEach(record -> {
              assertThat(Span.current().getSpanContext().isValid()).isTrue();
              throw new IllegalStateException("callback failed");
            }))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("callback failed");

    Iterator<ConsumerRecord<String, String>> nextPass = list.iterator();
    assertThat(nextPass.next().offset()).isZero();
    assertThat(Span.current().getSpanContext().isValid()).isFalse();
    assertThat(nextPass.next().offset()).isEqualTo(1);
    assertThat(nextPass.hasNext()).isFalse();
    assertProcessSpans(1);
  }

  @Test
  void invalidCallbackDoesNotBlockLaterTraversal() {
    ConsumerRecords<String, String> records = records(record(0));
    KafkaProcessingOwnershipUtil.recordPoll(records);
    List<ConsumerRecord<String, String>> list = list(records);

    assertThatThrownBy(() -> list.forEach(null)).isInstanceOf(NullPointerException.class);
    Iterator<ConsumerRecord<String, String>> nextPass = list.iterator();
    assertThat(nextPass.next().offset()).isZero();
    assertThat(nextPass.hasNext()).isFalse();
    assertProcessSpans(1);
  }

  @Test
  void repeatedTopicAndPartitionViewTraversalsStayUntraced() {
    ConsumerRecords<String, String> records = records(record(0), record(1));
    KafkaProcessingOwnershipUtil.recordPoll(records);
    Iterable<ConsumerRecord<String, String>> topic = iterable(records);
    List<ConsumerRecord<String, String>> list = list(records);

    topic.forEach(record -> assertThat(Span.current().getSpanContext().isValid()).isTrue());
    list.forEach(record -> assertThat(Span.current().getSpanContext().isValid()).isTrue());
    topic.forEach(record -> assertThat(Span.current().getSpanContext().isValid()).isFalse());
    list.forEach(record -> assertThat(Span.current().getSpanContext().isValid()).isFalse());
    list.spliterator()
        .forEachRemaining(
            record -> assertThat(Span.current().getSpanContext().isValid()).isFalse());
    Iterator<ConsumerRecord<String, String>> later = topic.iterator();
    assertThat(later.next().offset()).isZero();
    assertThat(Span.current().getSpanContext().isValid()).isFalse();
    assertProcessSpans(4);
  }

  @Test
  void acquiringUnusedViewIteratorLeavesNextIteratorUntraced() {
    ConsumerRecords<String, String> records = records(record(0));
    KafkaProcessingOwnershipUtil.recordPoll(records);
    Iterable<ConsumerRecord<String, String>> topic = iterable(records);
    Iterator<ConsumerRecord<String, String>> unused = topic.iterator();
    Iterator<ConsumerRecord<String, String>> later = topic.iterator();

    assertThat(later.next().offset()).isZero();
    assertThat(later.hasNext()).isFalse();
    assertThat(testing.spans()).isEmpty();
    assertThat(unused.next().offset()).isZero();
    assertThat(unused.hasNext()).isFalse();
    assertProcessSpans(1);
  }

  @Test
  void frameworkHandoffAfterSpliteratorAcquisitionSuppressesProcessSpan() {
    ConsumerRecords<String, String> records = records(record(0));
    KafkaProcessingOwnershipUtil.recordPoll(records);
    Spliterator<ConsumerRecord<String, String>> spliterator = list(records).spliterator();
    KafkaProcessingOwnershipUtil.markProcessingOwnedOutsideKafkaClient(records);

    assertThat(spliterator.tryAdvance(record -> {})).isTrue();
    list(records).forEach(record -> {});
    assertThat(testing.spans()).isEmpty();
  }

  @Test
  void repeatedDirectIteratorsEachTrace() {
    ConsumerRecords<String, String> records = records(record(0));
    KafkaProcessingOwnershipUtil.recordPoll(records);

    for (int pass = 0; pass < 2; pass++) {
      Iterator<ConsumerRecord<String, String>> iterator = iterator(records);
      assertThat(iterator.next().offset()).isZero();
      assertThat(iterator.hasNext()).isFalse();
    }
    assertProcessSpans(2);
  }

  @Test
  void repeatedListIteratorsKeepExistingTracing() {
    ConsumerRecords<String, String> records = records(record(0));
    KafkaProcessingOwnershipUtil.recordPoll(records);
    List<ConsumerRecord<String, String>> list = list(records);

    for (int pass = 0; pass < 2; pass++) {
      ListIterator<ConsumerRecord<String, String>> iterator = list.listIterator();
      assertThat(iterator.next().offset()).isZero();
      assertThat(iterator.hasNext()).isFalse();
    }
    assertProcessSpans(2);
  }

  private List<ConsumerRecord<String, String>> list(ConsumerRecords<String, String> records) {
    return TracingList.wrap(
        records.records(new TopicPartition("orders", 0)),
        factory.createConsumerProcessInstrumenter(),
        KafkaProcessingOwnershipUtil.rawProcessingEligibility(records, () -> true),
        KafkaConsumerContextUtil.create(null, "group", "client", null));
  }

  private Iterable<ConsumerRecord<String, String>> iterable(
      ConsumerRecords<String, String> records) {
    return TracingIterable.wrap(
        records.records("orders"),
        factory.createConsumerProcessInstrumenter(),
        KafkaProcessingOwnershipUtil.rawProcessingEligibility(records, () -> true),
        KafkaConsumerContextUtil.create(null, "group", "client", null));
  }

  private Iterator<ConsumerRecord<String, String>> iterator(
      ConsumerRecords<String, String> records) {
    Instrumenter<KafkaProcessRequest, Void> instrumenter =
        factory.createConsumerProcessInstrumenter();
    return TracingIterator.wrap(
        records.iterator(),
        instrumenter,
        KafkaProcessingOwnershipUtil.rawProcessingEligibility(records, () -> true),
        KafkaConsumerContextUtil.create(null, "group", "client", null));
  }

  private static void assertProcessSpans(int count) {
    assertThat(testing.spans())
        .hasSize(count)
        .extracting(SpanData::getKind)
        .containsOnly(SpanKind.CONSUMER);
    assertThat(Span.current().getSpanContext().isValid()).isFalse();
  }

  @SafeVarargs
  @SuppressWarnings({"varargs", "removal"})
  private static ConsumerRecords<String, String> records(
      ConsumerRecord<String, String>... records) {
    return new ConsumerRecords<>(singletonMap(new TopicPartition("orders", 0), asList(records)));
  }

  private static ConsumerRecord<String, String> record(long offset) {
    return new ConsumerRecord<>("orders", 0, offset, "key", "value");
  }
}
