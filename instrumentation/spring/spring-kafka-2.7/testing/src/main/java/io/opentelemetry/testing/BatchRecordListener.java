/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.testing;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.instrumentation.testing.GlobalTraceUtil;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;

class BatchRecordListener {

  private static final AtomicInteger lastBatchSize = new AtomicInteger();
  private static final AtomicInteger batchCount = new AtomicInteger();
  private static volatile CountDownLatch messageReceived = new CountDownLatch(2);
  private static volatile Runnable nestedConsumer;
  private int failureCount;

  @KafkaListener(
      id = "testBatchListener",
      topics = "testBatchTopic",
      containerFactory = "batchFactory")
  void listener(List<ConsumerRecord<String, String>> records) {
    lastBatchSize.set(records.size());
    batchCount.incrementAndGet();
    IntStream.range(0, records.size()).forEach(it -> messageReceived.countDown());

    GlobalTraceUtil.runWithSpan("consumer", () -> {});
    if (records.stream().anyMatch(record -> record.value().equals("nested"))) {
      Runnable callback = nestedConsumer;
      nestedConsumer = null;
      if (callback != null) {
        callback.run();
      }
    }
    records.forEach(record -> {
      if (record.value().equals("error") && failureCount < 2) {
        failureCount++;
        throw new IllegalArgumentException("boom");
      }
    });
  }

  static void reset(int expectedMessages) {
    messageReceived = new CountDownLatch(expectedMessages);
    lastBatchSize.set(0);
    batchCount.set(0);
  }

  static void waitForMessages() throws InterruptedException {
    assertThat(messageReceived.await(30, SECONDS)).isTrue();
  }

  static int getLastBatchSize() {
    return lastBatchSize.get();
  }

  static int getBatchCount() {
    return batchCount.get();
  }

  static void runOnNextNestedRecord(Runnable callback) {
    nestedConsumer = callback;
  }
}
