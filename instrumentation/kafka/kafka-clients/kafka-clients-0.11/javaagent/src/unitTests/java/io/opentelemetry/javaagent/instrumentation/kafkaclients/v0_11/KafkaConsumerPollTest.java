/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kafkaclients.v0_11;

import static io.opentelemetry.javaagent.instrumentation.kafkaclients.v0_11.KafkaProcessingOwnershipUtil.getRecords;
import static io.opentelemetry.javaagent.instrumentation.kafkaclients.v0_11.KafkaProcessingOwnershipUtil.markProcessingOwnedOutsideKafkaClient;
import static io.opentelemetry.javaagent.instrumentation.kafkaclients.v0_11.KafkaProcessingOwnershipUtil.rawProcessingEligibility;
import static io.opentelemetry.javaagent.instrumentation.kafkaclients.v0_11.KafkaProcessingOwnershipUtil.recordPoll;
import static java.util.Collections.singletonList;
import static java.util.Collections.singletonMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaConsumerContextUtil;
import io.opentelemetry.javaagent.bootstrap.kafka.KafkaConsumerPoll;
import io.opentelemetry.javaagent.bootstrap.kafka.KafkaFrameworkPoll;
import java.util.ArrayList;
import java.util.List;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;

class KafkaConsumerPollTest {

  @Test
  void interceptorReplacementRetainsOwnershipWhenPollInitializesFreshRecords() {
    Consumer<?, ?> consumer = mock(Consumer.class);
    ConsumerRecords<String, String> input = records("input");
    ConsumerRecords<String, String> replacement = records("replacement");
    Object previousConsumer = KafkaFrameworkPoll.currentConsumer().set(consumer);
    KafkaConsumerPoll poll = startPoll(consumer);
    try {
      KafkaConsumerPoll.markInterceptorRecords(input);
      assertRawProcessingEligibility(input, false);
      assertThat(poll.isFrameworkOwned()).isTrue();
      assertThat(getRecords(replacement).get(0)).isNotSameAs(getRecords(input).get(0));

      KafkaConsumerPoll.markInterceptorRecords(replacement);
      assertRawProcessingEligibility(replacement, false);

      recordPoll(replacement, getRecords(replacement), poll.isFrameworkOwned());
      assertRawProcessingEligibility(replacement, false);
    } finally {
      poll.close();
      KafkaFrameworkPoll.currentConsumer().restore(previousConsumer);
    }
    assertThat(KafkaConsumerPoll.isFrameworkPoll()).isFalse();
  }

  @Test
  void frameworkPollWithoutInterceptorsMarksReturnedBatchAndRecords() {
    Consumer<?, ?> consumer = mock(Consumer.class);
    ConsumerRecords<String, String> records = records("framework");
    Object previousConsumer = KafkaFrameworkPoll.currentConsumer().set(consumer);
    KafkaConsumerPoll poll = startPoll(consumer);
    try {
      assertThat(poll.isFrameworkOwned()).isTrue();
      recordPoll(records, getRecords(records), poll.isFrameworkOwned());
      assertRawProcessingEligibility(records, false);
    } finally {
      poll.close();
      KafkaFrameworkPoll.currentConsumer().restore(previousConsumer);
    }
  }

  @Test
  void nestedIndependentConsumerDoesNotInheritOwnershipAndRestoresOuterPoll() {
    Consumer<?, ?> frameworkConsumer = mock(Consumer.class);
    Consumer<?, ?> independentConsumer = mock(Consumer.class);
    ConsumerRecords<String, String> frameworkRecords = records("framework");
    ConsumerRecords<String, String> independentRecords = records("independent");
    Object previousConsumer = KafkaFrameworkPoll.currentConsumer().set(frameworkConsumer);
    KafkaConsumerPoll frameworkPoll = startPoll(frameworkConsumer);
    try {
      KafkaConsumerPoll.markInterceptorRecords(frameworkRecords);
      KafkaConsumerPoll independentPoll = startPoll(independentConsumer);
      try {
        assertThat(KafkaFrameworkPoll.currentConsumer().get()).isSameAs(frameworkConsumer);
        assertThat(KafkaConsumerPoll.isFrameworkPoll()).isFalse();
        KafkaConsumerPoll.markInterceptorRecords(independentRecords);
        assertThat(rawProcessingEligibility(independentRecords).getAsBoolean()).isTrue();
        assertThat(independentPoll.isFrameworkOwned()).isFalse();
        recordPoll(
            independentRecords, getRecords(independentRecords), independentPoll.isFrameworkOwned());
        assertRawProcessingEligibility(independentRecords, true);
      } finally {
        independentPoll.close();
      }

      assertThat(KafkaConsumerPoll.isFrameworkPoll()).isTrue();
      assertThat(frameworkPoll.isFrameworkOwned()).isTrue();
      recordPoll(frameworkRecords, getRecords(frameworkRecords), frameworkPoll.isFrameworkOwned());
      assertRawProcessingEligibility(frameworkRecords, false);
      assertRawProcessingEligibility(independentRecords, true);
    } finally {
      frameworkPoll.close();
      KafkaFrameworkPoll.currentConsumer().restore(previousConsumer);
    }
    assertThat(KafkaConsumerPoll.isFrameworkPoll()).isFalse();
  }

  @Test
  void laterRawPollOfSameConsumerResetsOwnershipOfReusedBatchAndRecords() {
    Consumer<?, ?> consumer = mock(Consumer.class);
    ConsumerRecords<String, String> records = records("reused");
    Object previousConsumer = KafkaFrameworkPoll.currentConsumer().set(consumer);
    KafkaConsumerPoll frameworkPoll = startPoll(consumer);
    try {
      KafkaConsumerPoll.markInterceptorRecords(records);
      recordPoll(records, getRecords(records), frameworkPoll.isFrameworkOwned());
      assertRawProcessingEligibility(records, false);
    } finally {
      frameworkPoll.close();
      KafkaFrameworkPoll.currentConsumer().restore(previousConsumer);
    }

    KafkaConsumerPoll rawPoll = startPoll(consumer);
    try {
      KafkaConsumerPoll.markInterceptorRecords(records);
      assertThat(rawPoll.isFrameworkOwned()).isFalse();
      recordPoll(records, getRecords(records), rawPoll.isFrameworkOwned());
      assertRawProcessingEligibility(records, true);
    } finally {
      rawPoll.close();
    }
  }

  @Test
  void exceptionalNestedPollRestoresOuterFrameworkConsumerAndInvocation() {
    Consumer<?, ?> outerConsumer = mock(Consumer.class);
    Consumer<?, ?> innerConsumer = mock(Consumer.class);
    ConsumerRecords<String, String> outerRecords = records("outer");
    ConsumerRecords<String, String> innerRecords = records("inner");
    Object previousConsumer = KafkaFrameworkPoll.currentConsumer().set(outerConsumer);
    KafkaConsumerPoll outerPoll = startPoll(outerConsumer);
    try {
      KafkaConsumerPoll.markInterceptorRecords(outerRecords);
      assertThatThrownBy(
              () -> {
                Object previous = KafkaFrameworkPoll.currentConsumer().set(innerConsumer);
                KafkaConsumerPoll innerPoll = startPoll(innerConsumer);
                try {
                  KafkaConsumerPoll.markInterceptorRecords(innerRecords);
                  assertRawProcessingEligibility(innerRecords, false);
                  throw new IllegalStateException("interceptor failure");
                } finally {
                  innerPoll.close();
                  KafkaFrameworkPoll.currentConsumer().restore(previous);
                }
              })
          .isInstanceOf(IllegalStateException.class)
          .hasMessage("interceptor failure");

      assertThat(KafkaFrameworkPoll.currentConsumer().get()).isSameAs(outerConsumer);
      assertThat(KafkaConsumerPoll.isFrameworkPoll()).isTrue();
      assertThat(outerPoll.isFrameworkOwned()).isTrue();
      recordPoll(outerRecords, getRecords(outerRecords), outerPoll.isFrameworkOwned());
      assertRawProcessingEligibility(outerRecords, false);
    } finally {
      outerPoll.close();
      KafkaFrameworkPoll.currentConsumer().restore(previousConsumer);
    }
    assertThat(KafkaConsumerPoll.isFrameworkPoll()).isFalse();
  }

  @Test
  void interceptorMarkerBelongsToCurrentPollAndIsClearedOnExit() {
    Consumer<?, ?> consumer = mock(Consumer.class);
    List<Object> outerMarked = new ArrayList<>();
    List<Object> innerMarked = new ArrayList<>();
    Object previousConsumer = KafkaFrameworkPoll.currentConsumer().set(consumer);
    KafkaConsumerPoll outerPoll = new KafkaConsumerPoll(consumer, outerMarked::add);
    try {
      KafkaConsumerPoll.markInterceptorRecords("outer");
      KafkaConsumerPoll innerPoll = new KafkaConsumerPoll(consumer, innerMarked::add);
      try {
        KafkaConsumerPoll.markInterceptorRecords("inner");
        KafkaConsumerPoll.markInterceptorRecords(null);
      } finally {
        innerPoll.close();
      }
      KafkaConsumerPoll.markInterceptorRecords("restored");
    } finally {
      outerPoll.close();
      KafkaFrameworkPoll.currentConsumer().restore(previousConsumer);
    }
    KafkaConsumerPoll.markInterceptorRecords("outside");

    assertThat(outerMarked).containsExactly("outer", "restored");
    assertThat(innerMarked).containsExactly("inner");
  }

  @Test
  void markerFailureDoesNotEscapeIntoInterceptorDispatch() {
    Consumer<?, ?> consumer = mock(Consumer.class);
    List<Object> marked = new ArrayList<>();
    Object previousConsumer = KafkaFrameworkPoll.currentConsumer().set(consumer);
    KafkaConsumerPoll poll =
        new KafkaConsumerPoll(
            consumer,
            records -> {
              marked.add(records);
              throw new IllegalStateException("marker failure");
            });
    try {
      KafkaConsumerPoll.markInterceptorRecords("input");
      KafkaConsumerPoll.markInterceptorRecords("replacement");
      assertThat(marked).containsExactly("input", "replacement");
    } finally {
      poll.close();
      KafkaFrameworkPoll.currentConsumer().restore(previousConsumer);
    }
  }

  private static KafkaConsumerPoll startPoll(Consumer<?, ?> consumer) {
    return new KafkaConsumerPoll(
        consumer,
        records -> markProcessingOwnedOutsideKafkaClient((ConsumerRecords<?, ?>) records));
  }

  private static void assertRawProcessingEligibility(
      ConsumerRecords<?, ?> records, boolean expected) {
    assertThat(rawProcessingEligibility(records).getAsBoolean()).isEqualTo(expected);
    assertThat(
            KafkaConsumerContextUtil.getRawProcessingEligibility(getRecords(records).get(0))
                .getAsBoolean())
        .isEqualTo(expected);
  }

  @SuppressWarnings("removal")
  private static ConsumerRecords<String, String> records(String value) {
    ConsumerRecord<String, String> record = new ConsumerRecord<>("topic", 0, 0, "key", value);
    return new ConsumerRecords<>(
        singletonMap(new TopicPartition("topic", 0), singletonList(record)));
  }
}
