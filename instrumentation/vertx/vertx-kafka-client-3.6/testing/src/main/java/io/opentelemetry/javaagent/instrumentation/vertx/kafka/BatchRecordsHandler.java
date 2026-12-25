/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.kafka;

import static io.opentelemetry.javaagent.bootstrap.kafka.KafkaClientsConsumerProcessTracing.processSpanEnabledSupplier;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.instrumentation.testing.GlobalTraceUtil;
import io.vertx.core.Handler;
import io.vertx.core.Vertx;
import io.vertx.kafka.client.consumer.KafkaConsumerRecord;
import io.vertx.kafka.client.consumer.KafkaConsumerRecords;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

class BatchRecordsHandler implements Handler<KafkaConsumerRecords<String, String>> {

  private final AtomicInteger lastBatchSize = new AtomicInteger();
  private final AtomicInteger remainingRecords = new AtomicInteger();
  private volatile CountDownLatch recordsProcessed = new CountDownLatch(0);
  private volatile CountDownLatch messageReceived = new CountDownLatch(0);

  @Override
  public void handle(KafkaConsumerRecords<String, String> records) {
    assertThat(processSpanEnabledSupplier().getAsBoolean()).isTrue();
    lastBatchSize.set(records.size());
    IntStream.range(0, records.size()).forEach(it -> messageReceived.countDown());

    GlobalTraceUtil.runWithSpan("batch consumer", () -> {});
    for (int i = 0; i < records.size(); ++i) {
      KafkaConsumerRecord<String, String> record = records.recordAt(i);
      if ("error".equals(record.value())) {
        throw new IllegalArgumentException("boom");
      }
    }
  }

  void reset(int expectedBatchSize) {
    messageReceived = new CountDownLatch(expectedBatchSize);
    lastBatchSize.set(0);
    remainingRecords.set(expectedBatchSize);
    recordsProcessed = new CountDownLatch(1);
  }

  void waitForMessages() throws InterruptedException {
    assertThat(messageReceived.await(30, SECONDS)).isTrue();
  }

  int getLastBatchSize() {
    return lastBatchSize.get();
  }

  boolean recordProcessed() {
    if (remainingRecords.decrementAndGet() != 0) {
      return false;
    }
    CountDownLatch processed = recordsProcessed;
    // Notify after the instrumentation wrapping the current handler has returned.
    Vertx.currentContext().runOnContext(ignored -> processed.countDown());
    return true;
  }

  void waitForProcessedRecords() throws InterruptedException {
    assertThat(recordsProcessed.await(30, SECONDS)).isTrue();
  }
}
