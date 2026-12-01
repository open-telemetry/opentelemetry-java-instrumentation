/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kafkaclients.v0_11;

import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaConsumerContextUtil;
import io.opentelemetry.javaagent.bootstrap.kafka.KafkaConsumerBatchState;
import java.util.function.BooleanSupplier;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;

public final class KafkaProcessingOwnershipUtil {

  private static final VirtualField<ConsumerRecords<?, ?>, KafkaConsumerBatchState> BATCH_STATE =
      VirtualField.find(ConsumerRecords.class, KafkaConsumerBatchState.class);

  private static final ScopedThreadValue<ConsumerRecords<?, ?>> currentBookkeepingBatch =
      new ScopedThreadValue<>();

  public static ScopedThreadValue<ConsumerRecords<?, ?>> currentBookkeepingBatch() {
    return currentBookkeepingBatch;
  }

  public static void recordPoll(ConsumerRecords<?, ?> records, boolean applicationPoll) {
    if (records.isEmpty()) {
      return;
    }

    BATCH_STATE.set(records, new KafkaConsumerBatchState(applicationPoll));
    for (ConsumerRecord<?, ?> record : KafkaConsumerContextUtil.getRecords(records)) {
      KafkaConsumerContextUtil.setRawProcessingEligibility(
          record, new KafkaConsumerBatchState(applicationPoll));
    }
  }

  public static void markProcessingOwnedOutsideKafkaClient(ConsumerRecords<?, ?> records) {
    if (records.isEmpty()) {
      return;
    }

    KafkaConsumerBatchState batchState = batchState(records, false);
    batchState.markProcessingOwnedOutsideKafkaClient();
    for (ConsumerRecord<?, ?> record : KafkaConsumerContextUtil.getRecords(records)) {
      BooleanSupplier recordEligibility =
          KafkaConsumerContextUtil.getRawProcessingEligibility(record);
      if (recordEligibility instanceof KafkaConsumerBatchState) {
        ((KafkaConsumerBatchState) recordEligibility).markProcessingOwnedOutsideKafkaClient();
      } else {
        KafkaConsumerContextUtil.setRawProcessingEligibility(record, batchState);
      }
    }
  }

  public static BooleanSupplier rawProcessingEligibility(ConsumerRecords<?, ?> records) {
    return () -> {
      KafkaConsumerBatchState batchState = BATCH_STATE.get(records);
      return records != currentBookkeepingBatch.get()
          && (batchState == null || batchState.getAsBoolean());
    };
  }

  private static KafkaConsumerBatchState batchState(
      ConsumerRecords<?, ?> records, boolean applicationPoll) {
    KafkaConsumerBatchState batchState = BATCH_STATE.get(records);
    if (batchState == null) {
      synchronized (records) {
        batchState = BATCH_STATE.get(records);
        if (batchState == null) {
          batchState = new KafkaConsumerBatchState(applicationPoll);
          BATCH_STATE.set(records, batchState);
        }
      }
    }
    return batchState;
  }

  private KafkaProcessingOwnershipUtil() {}
}
