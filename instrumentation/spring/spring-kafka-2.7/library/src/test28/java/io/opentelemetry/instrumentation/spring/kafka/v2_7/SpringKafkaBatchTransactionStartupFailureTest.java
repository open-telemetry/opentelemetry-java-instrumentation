/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.kafka.v2_7;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.instrumentation.testing.junit.messaging.KafkaMessagingMetricsAssertions.assertProcessDurationMetrics;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_BATCH_MESSAGE_COUNT;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_DESTINATION_NAME;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_DESTINATION_PARTITION_ID;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_OPERATION_NAME;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_OPERATION_TYPE;
import static java.util.Collections.emptyMap;
import static java.util.Collections.singletonList;
import static java.util.Collections.singletonMap;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaConsumerContextUtil;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.SpanDataAssert;
import java.time.Duration;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerGroupMetadata;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.clients.consumer.OffsetAndTimestamp;
import org.apache.kafka.clients.consumer.OffsetResetStrategy;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.AfterRollbackProcessor;
import org.springframework.kafka.listener.BatchInterceptor;
import org.springframework.kafka.listener.BatchMessageListener;
import org.springframework.kafka.listener.CompositeBatchInterceptor;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.KafkaMessageListenerContainer;
import org.springframework.kafka.support.TopicPartitionOffset;
import org.springframework.kafka.transaction.KafkaAwareTransactionManager;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;

/**
 * Exercises the batch thread-state cleanup when a transaction cannot be started after the batch
 * interceptor has already intercepted the poll: no listener and no success/failure callback runs,
 * so only {@code clearThreadState} can end the otherwise abandoned process span and restore the
 * thread context before the next poll.
 */
@SuppressWarnings({"deprecation", "unchecked"}) // deprecated container setters and generic mocks
class SpringKafkaBatchTransactionStartupFailureTest {

  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.spring-kafka-2.7";

  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @ParameterizedTest
  @ValueSource(ints = {-1, 0, 2})
  @SuppressWarnings("removal")
  void transactionStartupFailureEndsAbandonedBatchBeforeNextPoll(int filteredPolls)
      throws InterruptedException, ReflectiveOperationException {
    TopicPartition partition = new TopicPartition("orders", 0);
    RecordingBatchInterceptor delegate = new RecordingBatchInterceptor();

    CountDownLatch nextPollProbe = new CountDownLatch(1);
    AtomicReference<Context> nextPollContext = new AtomicReference<>();
    AtomicBoolean probed = new AtomicBoolean();

    MockConsumer<String, String> consumer =
        new MockConsumer<String, String>(OffsetResetStrategy.EARLIEST) {
          @SuppressWarnings(
              "removal") // both ConsumerGroupMetadata constructors are deprecated on latest
          @Override
          public ConsumerGroupMetadata groupMetadata() {
            return new ConsumerGroupMetadata("group", 1, "member", Optional.empty());
          }

          @Override
          public synchronized Map<TopicPartition, OffsetAndTimestamp> offsetsForTimes(
              Map<TopicPartition, Long> timestampsToSearch) {
            if (timestampsToSearch.isEmpty()) {
              return emptyMap();
            }
            return super.offsetsForTimes(timestampsToSearch);
          }

          @Override
          public synchronized ConsumerRecords<String, String> poll(Duration timeout) {
            // Only the poll that runs after the failed batch was intercepted and cleared is a
            // valid probe for a clean thread context. The probe span is created naturally on the
            // consumer thread and must be parentless, proving no abandoned context leaked.
            if (delegate.intercepted.get() > 0
                && delegate.cleared.get() > 0
                && probed.compareAndSet(false, true)) {
              testing.runWithSpan("next-poll-probe", () -> {});
              nextPollContext.compareAndSet(null, Context.current());
              nextPollProbe.countDown();
            }
            return super.poll(timeout);
          }
        };
    Map<TopicPartition, Long> beginningOffsets = new HashMap<>();
    beginningOffsets.put(partition, 0L);
    consumer.updateBeginningOffsets(beginningOffsets);
    consumer.schedulePollTask(
        () -> consumer.addRecord(new ConsumerRecord<>("orders", 0, 0, "key", "value")));

    ConsumerFactory<String, String> consumerFactory = mock();
    when(consumerFactory.createConsumer(any(), any(), any(), any())).thenReturn(consumer);

    KafkaAwareTransactionManager<String, String> transactionManager = mock();
    when(transactionManager.getProducerFactory()).thenReturn(mock(ProducerFactory.class));
    when(transactionManager.getTransaction(any(TransactionDefinition.class)))
        .thenThrow(new CannotCreateTransactionException("transaction could not be started"));

    AtomicInteger listenerInvocations = new AtomicInteger();
    ContainerProperties properties = new ContainerProperties(new TopicPartitionOffset("orders", 0));
    properties.setGroupId("group");
    properties.setPollTimeout(10);
    setTransactionManager(properties, transactionManager);
    properties.setMessageListener(
        (BatchMessageListener<String, String>)
            records -> {
              listenerInvocations.incrementAndGet();
              testing.runWithSpan("listener", () -> {});
            });

    AfterRollbackProcessor<String, String> afterRollbackProcessor = mock();
    when(afterRollbackProcessor.isProcessInTransaction()).thenReturn(false);

    KafkaMessageListenerContainer<String, String> container =
        new KafkaMessageListenerContainer<>(consumerFactory, properties);
    container.setInterceptBeforeTx(true);
    container.setAfterRollbackProcessor(afterRollbackProcessor);
    BatchInterceptor<String, String> instrumented =
        SpringKafkaTelemetry.create(testing.getOpenTelemetry()).createBatchInterceptor(delegate);
    AtomicReference<BatchInterceptor<String, String>> compositeRef = new AtomicReference<>();
    ConsumerRecords<String, String> nested =
        new ConsumerRecords<>(
            singletonMap(
                new TopicPartition("orders", 1),
                singletonList(new ConsumerRecord<>("orders", 1, 0, "key", "value"))));
    KafkaConsumerContextUtil.set(
        nested, KafkaConsumerContextUtil.create(Context.root(), null, null, null));
    ConsumerRecords<String, String> filtered = ConsumerRecords.empty();
    BatchInterceptor<String, String> app =
        (records, currentConsumer) -> {
          if (filteredPolls >= 0 && records != nested) {
            BatchInterceptor<String, String> composite = compositeRef.get();
            Context outerContext = Context.current();
            Span outerSpan = Span.current();
            composite.setupThreadState(currentConsumer);
            composite.intercept(nested, currentConsumer);
            composite.success(nested, currentConsumer);
            composite.clearThreadState(currentConsumer);
            for (int filteredPoll = 0; filteredPoll < filteredPolls; filteredPoll++) {
              composite.setupThreadState(currentConsumer);
              assertThat(composite.intercept(filtered, currentConsumer)).isNull();
              composite.clearThreadState(currentConsumer);
              assertThat(Context.current()).isSameAs(outerContext);
              assertThat(outerSpan.isRecording()).isTrue();
            }
          }
          return records;
        };
    BatchInterceptor<String, String> composite =
        new CompositeBatchInterceptor<>(
            (records, currentConsumer) -> records == filtered ? null : records, instrumented, app);
    compositeRef.set(composite);
    container.setBatchInterceptor(composite);

    try {
      container.start();
      assertThat(nextPollProbe.await(20, SECONDS)).isTrue();
    } finally {
      container.stop();
    }

    // The transaction startup was attempted, but neither the listener nor success/failure ran.
    verify(transactionManager, atLeastOnce()).getTransaction(any(TransactionDefinition.class));
    assertThat(listenerInvocations.get()).isZero();
    assertThat(delegate.success.get()).isEqualTo(filteredPolls < 0 ? 0 : 1);
    assertThat(delegate.failure.get()).isZero();
    // The batch interceptor was intercepted once and its clearThreadState ran.
    assertThat(delegate.intercepted.get()).isEqualTo(filteredPolls < 0 ? 1 : 2);
    assertThat(delegate.setup.get()).isGreaterThanOrEqualTo(1);
    assertThat(delegate.cleared.get()).isGreaterThanOrEqualTo(1);

    // The next poll ran with the original root context, not the abandoned process context.
    Context pollContext = nextPollContext.get();
    assertThat(pollContext).isNotNull();
    assertThat(Span.fromContext(pollContext).getSpanContext().isValid()).isFalse();

    // The abandoned process span was ended by clearThreadState and reported exactly once; the
    // probe span created on the next poll has no parent, showing the thread context was restored.
    if (filteredPolls < 0) {
      testing.waitAndAssertTraces(
          trace -> trace.hasSpansSatisfyingExactly(span -> assertProcessSpan(span, 0)),
          trace ->
              trace.hasSpansSatisfyingExactly(
                  span -> span.hasName("next-poll-probe").hasNoParent()));
    } else {
      testing.waitAndAssertSortedTraces(
          Comparator.comparing(trace ->
              trace.get(0).getName()
                  + trace.get(0).getAttributes().get(MESSAGING_DESTINATION_PARTITION_ID)),
          trace ->
              trace.hasSpansSatisfyingExactly(
                  span -> span.hasName("next-poll-probe").hasNoParent()),
          trace -> trace.hasSpansSatisfyingExactly(span -> assertProcessSpan(span, 0)),
          trace -> trace.hasSpansSatisfyingExactly(span -> assertProcessSpan(span, 1)));
      assertProcessDurationMetrics(testing, INSTRUMENTATION_NAME, "orders", "group", "1", 1, null);
    }
    assertProcessDurationMetrics(testing, INSTRUMENTATION_NAME, "orders", "group", "0", 1, null);
  }

  private static void setTransactionManager(
      ContainerProperties properties, PlatformTransactionManager transactionManager)
      throws ReflectiveOperationException {
    try {
      ContainerProperties.class
          .getMethod("setKafkaAwareTransactionManager", KafkaAwareTransactionManager.class)
          .invoke(properties, transactionManager);
    } catch (NoSuchMethodException ignored) {
      // Spring Kafka 2.8 only exposes the deprecated generic setter.
      ContainerProperties.class
          .getMethod("setTransactionManager", PlatformTransactionManager.class)
          .invoke(properties, transactionManager);
    }
  }

  private static SpanDataAssert assertProcessSpan(SpanDataAssert span, int partition) {
    return span.hasName("process orders")
        .hasKind(SpanKind.CONSUMER)
        .hasNoParent()
        .hasAttributesSatisfyingExactly(
            equalTo(stringKey("messaging.system.name"), "kafka"),
            equalTo(MESSAGING_DESTINATION_NAME, "orders"),
            equalTo(MESSAGING_DESTINATION_PARTITION_ID, Integer.toString(partition)),
            equalTo(MESSAGING_OPERATION_NAME, "process"),
            equalTo(MESSAGING_OPERATION_TYPE, "process"),
            equalTo(MESSAGING_BATCH_MESSAGE_COUNT, 1),
            equalTo(stringKey("messaging.consumer.group.name"), "group"));
  }

  private static final class RecordingBatchInterceptor implements BatchInterceptor<String, String> {

    final AtomicInteger setup = new AtomicInteger();
    final AtomicInteger intercepted = new AtomicInteger();
    final AtomicInteger success = new AtomicInteger();
    final AtomicInteger failure = new AtomicInteger();
    final AtomicInteger cleared = new AtomicInteger();

    @Override
    public ConsumerRecords<String, String> intercept(
        ConsumerRecords<String, String> records, Consumer<String, String> consumer) {
      intercepted.incrementAndGet();
      return records;
    }

    @Override
    public void success(
        ConsumerRecords<String, String> records, Consumer<String, String> consumer) {
      success.incrementAndGet();
    }

    @Override
    public void failure(
        ConsumerRecords<String, String> records,
        Exception exception,
        Consumer<String, String> consumer) {
      failure.incrementAndGet();
    }

    @Override
    public void setupThreadState(Consumer<?, ?> consumer) {
      setup.incrementAndGet();
    }

    @Override
    public void clearThreadState(Consumer<?, ?> consumer) {
      cleared.incrementAndGet();
    }
  }
}
