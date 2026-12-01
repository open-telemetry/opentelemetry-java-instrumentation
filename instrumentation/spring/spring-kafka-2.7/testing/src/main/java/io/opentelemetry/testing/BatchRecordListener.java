/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.testing;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.instrumentation.testing.GlobalTraceUtil;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;

class BatchRecordListener {

  private final AtomicInteger lastBatchSize = new AtomicInteger();
  private final Set<String> processingSpanIds = ConcurrentHashMap.newKeySet();
  private volatile CountDownLatch messageReceived = new CountDownLatch(0);
  private volatile Runnable nestedConsumer;
  private int failureCount;

  @KafkaListener(
      id = "testBatchListener",
      topics = "testBatchTopic",
      containerFactory = "batchFactory")
  void listener(List<ConsumerRecord<String, String>> records) {
    CountDownLatch received = messageReceived;
    boolean trackingBatch = received.getCount() > 0;
    if (trackingBatch) {
      lastBatchSize.set(records.size());
      processingSpanIds.add(Span.current().getSpanContext().getSpanId());
    }
    try {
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
    } finally {
      if (trackingBatch) {
        IntStream.range(0, records.size()).forEach(it -> received.countDown());
      }
    }
  }

  void reset(int expectedMessages) {
    lastBatchSize.set(0);
    processingSpanIds.clear();
    messageReceived = new CountDownLatch(expectedMessages);
  }

  void waitForMessages() throws InterruptedException {
    assertThat(messageReceived.await(30, SECONDS)).isTrue();
  }

  void waitForProcessingSpans(InstrumentationExtension testing) {
    // The enclosing processing spans end only after the listener returns.
    await()
        .atMost(Duration.ofSeconds(30))
        .untilAsserted(() ->
            assertThat(testing.spans())
                .extracting(SpanData::getSpanId)
                .containsAll(processingSpanIds));
  }

  int getLastBatchSize() {
    return lastBatchSize.get();
  }

  void runOnNextNestedRecord(Runnable callback) {
    nestedConsumer = callback;
  }
}
