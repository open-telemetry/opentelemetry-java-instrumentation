/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kafkaclients.v0_11;

import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaConsumerContextUtil;
import io.opentelemetry.javaagent.bootstrap.kafka.KafkaConsumerBatchState;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;

public final class KafkaProcessingOwnershipUtil {

  private static final VirtualField<ConsumerRecords<?, ?>, KafkaConsumerBatchState> BATCH_STATE =
      VirtualField.find(ConsumerRecords.class, KafkaConsumerBatchState.class);
  private static final ScopedThreadValue<ConsumerRecords<?, ?>> currentMembershipRead =
      new ScopedThreadValue<>();

  // only used by tests
  public static void recordPoll(ConsumerRecords<?, ?> records) {
    recordPoll(records, getRecords(records), false);
  }

  static void recordPoll(
      ConsumerRecords<?, ?> records,
      List<ConsumerRecord<?, ?>> membership,
      boolean processingOwnedOutsideKafkaClient) {
    if (records.isEmpty()) {
      return;
    }

    KafkaConsumerBatchState batchState = new KafkaConsumerBatchState();
    if (processingOwnedOutsideKafkaClient) {
      batchState.markProcessingOwnedOutsideKafkaClient();
    }
    BATCH_STATE.set(records, batchState);
    for (ConsumerRecord<?, ?> record : membership) {
      KafkaConsumerBatchState recordState = new KafkaConsumerBatchState();
      if (processingOwnedOutsideKafkaClient) {
        recordState.markProcessingOwnedOutsideKafkaClient();
      }
      KafkaConsumerContextUtil.setRawProcessingEligibility(record, recordState);
    }
  }

  static List<ConsumerRecord<?, ?>> getRecords(ConsumerRecords<?, ?> records) {
    ConsumerRecords<?, ?> previous = currentMembershipRead.set(records);
    try {
      return KafkaConsumerContextUtil.getRecords(records);
    } finally {
      currentMembershipRead.restore(previous);
    }
  }

  static boolean isReadingMembership(ConsumerRecords<?, ?> records) {
    return currentMembershipRead.get() == records;
  }

  public static void markProcessingOwnedOutsideKafkaClient(ConsumerRecords<?, ?> records) {
    if (records.isEmpty()) {
      return;
    }

    KafkaConsumerBatchState batchState = batchState(records);
    batchState.markProcessingOwnedOutsideKafkaClient();
    for (ConsumerRecord<?, ?> record : getRecords(records)) {
      markRecordProcessingOwnedOutsideKafkaClient(record, batchState);
    }
  }

  public static void markProcessingOwnedOutsideKafkaClient(
      List<? extends ConsumerRecord<?, ?>> records) {
    KafkaConsumerBatchState fallbackState = new KafkaConsumerBatchState();
    fallbackState.markProcessingOwnedOutsideKafkaClient();
    // The list may be a TracingList. Read its membership without traversing a tracing iterator.
    for (ConsumerRecord<?, ?> record : records.toArray(new ConsumerRecord<?, ?>[0])) {
      markRecordProcessingOwnedOutsideKafkaClient(record, fallbackState);
    }
  }

  private static void markRecordProcessingOwnedOutsideKafkaClient(
      ConsumerRecord<?, ?> record, KafkaConsumerBatchState fallbackState) {
    BooleanSupplier recordEligibility =
        KafkaConsumerContextUtil.getRawProcessingEligibility(record);
    if (recordEligibility instanceof KafkaConsumerBatchState) {
      ((KafkaConsumerBatchState) recordEligibility).markProcessingOwnedOutsideKafkaClient();
    } else {
      KafkaConsumerContextUtil.setRawProcessingEligibility(record, fallbackState);
    }
  }

  public static BooleanSupplier rawProcessingEligibility(ConsumerRecords<?, ?> records) {
    return () -> {
      KafkaConsumerBatchState batchState = BATCH_STATE.get(records);
      return batchState == null || batchState.getAsBoolean();
    };
  }

  private static KafkaConsumerBatchState batchState(ConsumerRecords<?, ?> records) {
    KafkaConsumerBatchState batchState = BATCH_STATE.get(records);
    if (batchState == null) {
      synchronized (records) {
        batchState = BATCH_STATE.get(records);
        if (batchState == null) {
          batchState = new KafkaConsumerBatchState();
          BATCH_STATE.set(records, batchState);
        }
      }
    }
    return batchState;
  }

  private KafkaProcessingOwnershipUtil() {}
}
