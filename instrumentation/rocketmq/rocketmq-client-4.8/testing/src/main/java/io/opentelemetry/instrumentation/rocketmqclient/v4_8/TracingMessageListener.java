/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.rocketmqclient.v4_8;

import static io.opentelemetry.instrumentation.testing.GlobalTraceUtil.runWithSpan;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.rocketmq.client.consumer.listener.ConsumeOrderlyContext;
import org.apache.rocketmq.client.consumer.listener.ConsumeOrderlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerOrderly;
import org.apache.rocketmq.common.message.MessageExt;

class TracingMessageListener implements MessageListenerOrderly {

  private final AtomicBoolean failurePending = new AtomicBoolean();
  private final AtomicInteger lastBatchSize = new AtomicInteger();
  private final Set<String> processingSpanIds = ConcurrentHashMap.newKeySet();
  private volatile CountDownLatch messageReceived = new CountDownLatch(1);

  @Override
  public ConsumeOrderlyStatus consumeMessage(
      List<MessageExt> list, ConsumeOrderlyContext consumeOrderlyContext) {
    lastBatchSize.set(list.size());
    processingSpanIds.add(Span.current().getSpanContext().getSpanId());
    try {
      runWithSpan("messageListener", () -> {});
      if (failurePending.compareAndSet(true, false)) {
        return ConsumeOrderlyStatus.SUSPEND_CURRENT_QUEUE_A_MOMENT;
      }
      return ConsumeOrderlyStatus.SUCCESS;
    } finally {
      list.forEach(message -> messageReceived.countDown());
    }
  }

  void reset() {
    reset(1);
  }

  void reset(int expectedMessages) {
    messageReceived = new CountDownLatch(expectedMessages);
    lastBatchSize.set(0);
    processingSpanIds.clear();
  }

  void failNextMessage() {
    failurePending.set(true);
  }

  void waitForMessages() throws InterruptedException {
    assertThat(messageReceived.await(30, SECONDS)).isTrue();
  }

  void waitForProcessing(InstrumentationExtension testing) throws InterruptedException {
    waitForMessages();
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
}
