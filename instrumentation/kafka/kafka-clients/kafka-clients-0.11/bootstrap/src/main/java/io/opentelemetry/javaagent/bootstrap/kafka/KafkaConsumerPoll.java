/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.kafka;

import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;
import io.opentelemetry.instrumentation.api.internal.Timer;
import javax.annotation.Nullable;

public final class KafkaConsumerPoll {
  private static final ScopedThreadValue<KafkaConsumerPoll> currentPoll = new ScopedThreadValue<>();

  private final Timer timer = Timer.start();
  private final boolean frameworkOwned;
  @Nullable private final KafkaConsumerPoll previous;

  public KafkaConsumerPoll(Object consumer) {
    frameworkOwned = KafkaFrameworkPoll.currentConsumer().get() == consumer;
    previous = currentPoll.set(this);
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
