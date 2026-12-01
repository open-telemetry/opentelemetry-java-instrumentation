/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kafkaclients.v0_11;

import io.opentelemetry.instrumentation.api.internal.ScopedThreadSuppression;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaConsumerContextUtil;
import io.opentelemetry.javaagent.bootstrap.kafka.KafkaConsumerBatchState;
import io.opentelemetry.javaagent.bootstrap.kafka.KafkaConsumerPoll;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;

public final class KafkaProcessingOwnershipUtil {

  private static final VirtualField<ConsumerRecords<?, ?>, KafkaConsumerBatchState> BATCH_STATE =
      VirtualField.find(ConsumerRecords.class, KafkaConsumerBatchState.class);
  private static final ScopedThreadSuppression readingMembership = new ScopedThreadSuppression();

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

    BATCH_STATE.set(records, new KafkaConsumerBatchState(!processingOwnedOutsideKafkaClient));
    for (ConsumerRecord<?, ?> record : membership) {
      KafkaConsumerContextUtil.setRawProcessingEligibility(
          record, new KafkaConsumerBatchState(!processingOwnedOutsideKafkaClient));
    }
  }

  static List<ConsumerRecord<?, ?>> getRecords(ConsumerRecords<?, ?> records) {
    boolean acquired = readingMembership.tryAcquire();
    try {
      return KafkaConsumerContextUtil.getRecords(records);
    } finally {
      if (acquired) {
        readingMembership.release();
      }
    }
  }

  static boolean isReadingMembership() {
    return readingMembership.isActive();
  }

  static boolean markInterceptorInput(ConsumerRecords<?, ?> records) {
    if (!KafkaConsumerPoll.isFrameworkPoll()) {
      return false;
    }
    markProcessingOwnedOutsideKafkaClient(records);
    return true;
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
    KafkaConsumerBatchState fallbackState = new KafkaConsumerBatchState(false);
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
          batchState = new KafkaConsumerBatchState(false);
          BATCH_STATE.set(records, batchState);
        }
      }
    }
    return batchState;
  }

  private KafkaProcessingOwnershipUtil() {}
}
