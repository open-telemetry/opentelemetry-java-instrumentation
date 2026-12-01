/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kafkaclients.v0_11;

import static io.opentelemetry.javaagent.instrumentation.kafkaclients.v0_11.KafkaProcessingOwnershipUtil.currentBookkeepingBatch;
import static java.util.Collections.singletonList;
import static java.util.Collections.singletonMap;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.function.BooleanSupplier;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;

class KafkaConsumerBatchStateTest {

  @Test
  void shouldTraceApplicationPoll() {
    ConsumerRecords<String, String> records = records();
    KafkaProcessingOwnershipUtil.recordPoll(records, true);

    assertThat(KafkaProcessingOwnershipUtil.rawProcessingEligibility(records).getAsBoolean())
        .isTrue();
  }

  @Test
  void shouldHonorClaimBeforeIteratorCreation() {
    ConsumerRecords<String, String> records = records();
    KafkaProcessingOwnershipUtil.recordPoll(records, true);
    KafkaProcessingOwnershipUtil.markProcessingOwnedOutsideKafkaClient(records);

    BooleanSupplier rawProcessingEligibility =
        KafkaProcessingOwnershipUtil.rawProcessingEligibility(records);
    assertThat(rawProcessingEligibility.getAsBoolean()).isFalse();
  }

  @Test
  void shouldHonorClaimAfterIteratorCreation() {
    ConsumerRecords<String, String> records = records();
    KafkaProcessingOwnershipUtil.recordPoll(records, true);

    BooleanSupplier rawProcessingEligibility =
        KafkaProcessingOwnershipUtil.rawProcessingEligibility(records);
    KafkaProcessingOwnershipUtil.markProcessingOwnedOutsideKafkaClient(records);

    assertThat(rawProcessingEligibility.getAsBoolean()).isFalse();
  }

  @Test
  void shouldNotTraceFrameworkPoll() {
    ConsumerRecords<String, String> records = records();
    KafkaProcessingOwnershipUtil.recordPoll(records, false);

    assertThat(KafkaProcessingOwnershipUtil.rawProcessingEligibility(records).getAsBoolean())
        .isFalse();
  }

  @Test
  void shouldSuppressOnlyBatchUndergoingBookkeeping() {
    ConsumerRecords<String, String> records = records();
    ConsumerRecords<String, String> unrelatedRecords = records();
    KafkaProcessingOwnershipUtil.recordPoll(records, true);
    KafkaProcessingOwnershipUtil.recordPoll(unrelatedRecords, true);

    ConsumerRecords<?, ?> previous = currentBookkeepingBatch().set(records);
    try {
      assertThat(KafkaProcessingOwnershipUtil.rawProcessingEligibility(records).getAsBoolean())
          .isFalse();
      assertThat(
              KafkaProcessingOwnershipUtil.rawProcessingEligibility(unrelatedRecords)
                  .getAsBoolean())
          .isTrue();
    } finally {
      currentBookkeepingBatch().restore(previous);
    }

    assertThat(KafkaProcessingOwnershipUtil.rawProcessingEligibility(records).getAsBoolean())
        .isTrue();
  }

  @SuppressWarnings("removal")
  private static ConsumerRecords<String, String> records() {
    TopicPartition partition = new TopicPartition("test", 0);
    return new ConsumerRecords<>(singletonMap(partition, singletonList(record())));
  }

  private static ConsumerRecord<String, String> record() {
    return new ConsumerRecord<>("test", 0, 0, "key", "value");
  }
}
