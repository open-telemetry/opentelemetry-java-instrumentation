/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.rocketmqclient.v4_8;

import static io.opentelemetry.instrumentation.testing.GlobalTraceUtil.runWithSpan;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.rocketmq.client.consumer.listener.ConsumeOrderlyContext;
import org.apache.rocketmq.client.consumer.listener.ConsumeOrderlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerOrderly;
import org.apache.rocketmq.client.hook.ConsumeMessageContext;
import org.apache.rocketmq.client.hook.ConsumeMessageHook;
import org.apache.rocketmq.common.message.MessageExt;

class TracingMessageListener implements MessageListenerOrderly, ConsumeMessageHook {

  private final AtomicBoolean failurePending = new AtomicBoolean();
  private final AtomicInteger lastBatchSize = new AtomicInteger();
  private volatile CountDownLatch messageReceived = new CountDownLatch(1);

  @Override
  public ConsumeOrderlyStatus consumeMessage(
      List<MessageExt> list, ConsumeOrderlyContext consumeOrderlyContext) {
    lastBatchSize.set(list.size());
    runWithSpan("messageListener", () -> {});
    if (failurePending.compareAndSet(true, false)) {
      return ConsumeOrderlyStatus.SUSPEND_CURRENT_QUEUE_A_MOMENT;
    }
    return ConsumeOrderlyStatus.SUCCESS;
  }

  void reset() {
    reset(1);
  }

  void reset(int expectedMessages) {
    messageReceived = new CountDownLatch(expectedMessages);
    lastBatchSize.set(0);
  }

  @Override
  public String hookName() {
    return "test-consumption-completion";
  }

  @Override
  public void consumeMessageBefore(ConsumeMessageContext context) {}

  @Override
  public void consumeMessageAfter(ConsumeMessageContext context) {
    // Registered after the tracing hook, so its spans have already ended.
    context.getMsgList().forEach(message -> messageReceived.countDown());
  }

  void failNextMessage() {
    failurePending.set(true);
  }

  void waitForMessages() throws InterruptedException {
    assertThat(messageReceived.await(30, SECONDS)).isTrue();
  }

  int getLastBatchSize() {
    return lastBatchSize.get();
  }
}
