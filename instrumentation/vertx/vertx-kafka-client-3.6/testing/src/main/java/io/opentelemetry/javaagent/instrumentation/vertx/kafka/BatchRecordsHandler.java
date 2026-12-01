/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.kafka;

import static io.opentelemetry.javaagent.bootstrap.kafka.KafkaClientsConsumerProcessTracing.processSpanEnabledSupplier;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.instrumentation.testing.GlobalTraceUtil;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.vertx.core.Handler;
import io.vertx.kafka.client.consumer.KafkaConsumerRecord;
import io.vertx.kafka.client.consumer.KafkaConsumerRecords;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

class BatchRecordsHandler implements Handler<KafkaConsumerRecords<String, String>> {

  static final BatchRecordsHandler INSTANCE = new BatchRecordsHandler();

  private static final AtomicInteger lastBatchSize = new AtomicInteger();
  private static final Set<String> processingSpanIds = ConcurrentHashMap.newKeySet();
  private static volatile CountDownLatch messageReceived = new CountDownLatch(0);
  private static volatile CountDownLatch recordsProcessed = new CountDownLatch(0);

  private BatchRecordsHandler() {}

  @Override
  public void handle(KafkaConsumerRecords<String, String> records) {
    assertThat(processSpanEnabledSupplier().getAsBoolean()).isTrue();
    lastBatchSize.set(records.size());
    processingSpanIds.add(Span.current().getSpanContext().getSpanId());
    try {
      GlobalTraceUtil.runWithSpan("batch consumer", () -> {});
      for (int i = 0; i < records.size(); ++i) {
        KafkaConsumerRecord<String, String> record = records.recordAt(i);
        if ("error".equals(record.value())) {
          throw new IllegalArgumentException("boom");
        }
      }
    } finally {
      IntStream.range(0, records.size()).forEach(it -> messageReceived.countDown());
    }
  }

  static void reset(int expectedBatchSize) {
    messageReceived = new CountDownLatch(expectedBatchSize);
    lastBatchSize.set(0);
    recordsProcessed = new CountDownLatch(expectedBatchSize);
    processingSpanIds.clear();
  }

  static void waitForMessages() throws InterruptedException {
    assertThat(messageReceived.await(30, SECONDS)).isTrue();
  }

  static int getLastBatchSize() {
    return lastBatchSize.get();
  }

  static boolean recordProcessed() {
    processingSpanIds.add(Span.current().getSpanContext().getSpanId());
    recordsProcessed.countDown();
    return recordsProcessed.getCount() == 0;
  }

  static void waitForProcessing(InstrumentationExtension testing) throws InterruptedException {
    assertThat(recordsProcessed.await(30, SECONDS)).isTrue();
    // Both batch and per-record processing spans end after their handlers return.
    await()
        .atMost(Duration.ofSeconds(30))
        .untilAsserted(() ->
            assertThat(testing.spans())
                .extracting(SpanData::getSpanId)
                .containsAll(processingSpanIds));
  }
}
