/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.kafka;

import static java.util.logging.Level.FINE;

import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;
import io.opentelemetry.instrumentation.api.internal.Timer;
import java.util.function.Consumer;
import java.util.logging.Logger;
import javax.annotation.Nullable;

public final class KafkaConsumerPoll {
  private static final Logger logger = Logger.getLogger(KafkaConsumerPoll.class.getName());
  private static final ScopedThreadValue<KafkaConsumerPoll> currentPoll = new ScopedThreadValue<>();

  private final Timer timer = Timer.start();
  private final boolean frameworkOwned;
  private final Consumer<Object> interceptorRecordsMarker;
  @Nullable private final KafkaConsumerPoll previous;

  public KafkaConsumerPoll(Object consumer, Consumer<Object> interceptorRecordsMarker) {
    frameworkOwned = KafkaFrameworkPoll.currentConsumer().get() == consumer;
    this.interceptorRecordsMarker = interceptorRecordsMarker;
    previous = currentPoll.set(this);
  }

  public static void markInterceptorRecords(@Nullable Object records) {
    KafkaConsumerPoll poll = currentPoll.get();
    if (poll == null || !poll.frameworkOwned || records == null) {
      return;
    }
    try {
      poll.interceptorRecordsMarker.accept(records);
    } catch (Throwable t) {
      logger.log(FINE, "Failed to mark Kafka interceptor records", t);
    }
  }

  public static boolean isFrameworkPoll() {
    KafkaConsumerPoll poll = currentPoll.get();
    return poll != null && poll.frameworkOwned;
  }

  public Timer getTimer() {
    return timer;
  }

  public boolean isFrameworkOwned() {
    return frameworkOwned;
  }

  public void close() {
    currentPoll.restore(previous);
  }
}
