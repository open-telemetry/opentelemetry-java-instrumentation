/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kafkaconnect.v2_6;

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

class KafkaConnectOwnershipTest {

  private static final VirtualField<ConsumerRecords<?, ?>, KafkaConsumerBatchState> BATCH_STATE =
      VirtualField.find(ConsumerRecords.class, KafkaConsumerBatchState.class);

  @AfterEach
  void clearFrameworkConsumer() {
    currentFrameworkConsumer().restore(null);
  }

  @Test
  void workerPollClaimsBatchAndRestoresNestedRawKafkaProcessing() {
    ConsumerRecords<String, String> records = records();
    KafkaConsumerBatchState state = new KafkaConsumerBatchState(true);
    BATCH_STATE.set(records, state);

    Object consumer = new Object();
    Object previous = WorkerSinkTaskInstrumentation.PollConsumerAdvice.onEnter(consumer);
    assertThat(currentFrameworkConsumer().get()).isSameAs(consumer);

    WorkerSinkTaskInstrumentation.PollConsumerAdvice.onExit(previous, records);

    assertThat(state.getAsBoolean()).isFalse();
    assertThat(currentFrameworkConsumer().get()).isNull();
  }

  @Test
  void workerPollFailureRestoresNestedRawKafkaProcessing() {
    Object previous = WorkerSinkTaskInstrumentation.PollConsumerAdvice.onEnter(new Object());

    WorkerSinkTaskInstrumentation.PollConsumerAdvice.onExit(previous, null);

    assertThat(currentFrameworkConsumer().get()).isNull();
  }

  @Test
  void nestedPollFailureRestoresOuterConsumer() {
    Object consumer = new Object();
    Object nestedConsumer = new Object();
    Object outer = WorkerSinkTaskInstrumentation.PollConsumerAdvice.onEnter(consumer);
    Object inner = WorkerSinkTaskInstrumentation.PollConsumerAdvice.onEnter(nestedConsumer);
    assertThat(currentFrameworkConsumer().get()).isSameAs(nestedConsumer);

    WorkerSinkTaskInstrumentation.PollConsumerAdvice.onExit(inner, null);
    assertThat(currentFrameworkConsumer().get()).isSameAs(consumer);

    ConsumerRecords<String, String> records = records();
    WorkerSinkTaskInstrumentation.PollConsumerAdvice.onExit(outer, records);
    assertThat(currentFrameworkConsumer().get()).isNull();
    assertThat(BATCH_STATE.get(records).getAsBoolean()).isFalse();
    assertThat(
            KafkaConsumerContextUtil.getRawProcessingEligibility(records.iterator().next())
                .getAsBoolean())
        .isFalse();
  }

  @SuppressWarnings("removal")
  private static ConsumerRecords<String, String> records() {
    TopicPartition partition = new TopicPartition("topic", 0);
    ConsumerRecord<String, String> record = new ConsumerRecord<>("topic", 0, 0, "key", "value");
    return new ConsumerRecords<>(singletonMap(partition, singletonList(record)));
  }
}
