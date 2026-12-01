/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kafkaclients.v0_11;

import static io.opentelemetry.javaagent.bootstrap.kafka.KafkaClientsConsumerProcessTracing.currentFrameworkConsumer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class KafkaClientsConsumerProcessTracingTest {

  @Test
  void shouldRestoreOuterConsumerAfterNestedFrameworkPollFailure() {
    Object outerConsumer = new Object();
    Object innerConsumer = new Object();
    Object previous = currentFrameworkConsumer().set(outerConsumer);
    try {
      assertThatThrownBy(
              () -> {
                Object outer = currentFrameworkConsumer().set(innerConsumer);
                try {
                  assertThat(currentFrameworkConsumer().get()).isSameAs(innerConsumer);
                  throw new IllegalStateException("test");
                } finally {
                  currentFrameworkConsumer().restore(outer);
                }
              })
          .isInstanceOf(IllegalStateException.class);

      assertThat(currentFrameworkConsumer().get()).isSameAs(outerConsumer);
    } finally {
      currentFrameworkConsumer().restore(previous);
    }

    assertThat(currentFrameworkConsumer().get()).isNull();
  }
}
