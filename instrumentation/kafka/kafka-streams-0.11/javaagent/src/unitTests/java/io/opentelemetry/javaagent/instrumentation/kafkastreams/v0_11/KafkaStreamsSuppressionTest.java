/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kafkastreams.v0_11;

import static io.opentelemetry.javaagent.bootstrap.kafka.KafkaClientsConsumerProcessTracing.currentFrameworkConsumer;
import static java.util.Collections.singletonList;
import static java.util.Collections.singletonMap;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaConsumerContextUtil;
import io.opentelemetry.javaagent.bootstrap.kafka.KafkaConsumerBatchState;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class KafkaStreamsSuppressionTest {

  private static final VirtualField<ConsumerRecords<?, ?>, KafkaConsumerBatchState> BATCH_STATE =
      VirtualField.find(ConsumerRecords.class, KafkaConsumerBatchState.class);

  @AfterEach
  void clearFrameworkConsumer() {
    currentFrameworkConsumer().restore(null);
  }

  @Test
  void pollSelectsConsumerAndMarksBatch() {
    ConsumerRecords<String, String> records = records();
    KafkaConsumerBatchState state = new KafkaConsumerBatchState(true);
    BATCH_STATE.set(records, state);

    Object consumer = new Object();
    Object previous = StreamThreadInstrumentation.PollRequestsAdvice.onEnter(consumer);
    assertThat(currentFrameworkConsumer().get()).isSameAs(consumer);

    StreamThreadInstrumentation.PollRequestsAdvice.onExit(previous, records);

    assertThat(state.getAsBoolean()).isFalse();
    assertThat(
            KafkaConsumerContextUtil.getRawProcessingEligibility(records.iterator().next())
                .getAsBoolean())
        .isFalse();
    assertThat(currentFrameworkConsumer().get()).isNull();
  }

  @Test
  void pollFailureRestoresConsumer() {
    Object previous = StreamThreadInstrumentation.PollRequestsAdvice.onEnter(new Object());

    StreamThreadInstrumentation.PollRequestsAdvice.onExit(previous, null);

    assertThat(currentFrameworkConsumer().get()).isNull();
  }

  @Test
  void standbyUpdateSelectsRestoreConsumer() {
    Object consumer = new Object();
    Object previous = StreamThreadInstrumentation.StandbyTaskUpdateAdvice.onEnter(consumer);
    assertThat(currentFrameworkConsumer().get()).isSameAs(consumer);

    StreamThreadInstrumentation.StandbyTaskUpdateAdvice.onExit(previous);

    assertThat(currentFrameworkConsumer().get()).isNull();
  }

  @Test
  void nestedPollAndStandbyUpdateRestoreOuterConsumer() {
    Object consumer = new Object();
    Object restoreConsumer = new Object();
    Object outer = StreamThreadInstrumentation.PollRequestsAdvice.onEnter(consumer);
    Object inner = StreamThreadInstrumentation.StandbyTaskUpdateAdvice.onEnter(restoreConsumer);
    assertThat(currentFrameworkConsumer().get()).isSameAs(restoreConsumer);

    StreamThreadInstrumentation.StandbyTaskUpdateAdvice.onExit(inner);
    assertThat(currentFrameworkConsumer().get()).isSameAs(consumer);

    StreamThreadInstrumentation.PollRequestsAdvice.onExit(outer, null);
    assertThat(currentFrameworkConsumer().get()).isNull();
  }

  @Test
  void mainConsumerPollMarksBatchAndRestoresOuterConsumer() {
    Object consumer = new Object();
    Object mainConsumer = new Object();
    Object outer = StreamThreadInstrumentation.PollRequestsAdvice.onEnter(consumer);
    Object inner = StreamThreadInstrumentation.MainConsumerPollRequestsAdvice.onEnter(mainConsumer);
    assertThat(currentFrameworkConsumer().get()).isSameAs(mainConsumer);

    ConsumerRecords<String, String> records = records();
    StreamThreadInstrumentation.MainConsumerPollRequestsAdvice.onExit(inner, records);
    assertThat(currentFrameworkConsumer().get()).isSameAs(consumer);
    assertThat(BATCH_STATE.get(records).getAsBoolean()).isFalse();

    StreamThreadInstrumentation.PollRequestsAdvice.onExit(outer, null);
    assertThat(currentFrameworkConsumer().get()).isNull();
  }

  @SuppressWarnings("removal")
  private static ConsumerRecords<String, String> records() {
    TopicPartition partition = new TopicPartition("topic", 0);
    ConsumerRecord<String, String> record = new ConsumerRecord<>("topic", 0, 0, "key", "value");
    return new ConsumerRecords<>(singletonMap(partition, singletonList(record)));
  }
}
