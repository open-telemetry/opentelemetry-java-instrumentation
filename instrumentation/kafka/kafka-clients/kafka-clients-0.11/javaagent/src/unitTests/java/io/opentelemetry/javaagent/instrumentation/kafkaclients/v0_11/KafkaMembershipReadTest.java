/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kafkaclients.v0_11;

import static java.util.Collections.singletonList;
import static java.util.Collections.singletonMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class KafkaMembershipReadTest {

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void nestedMembershipReadRestoresOuterBatch(boolean failNestedRead) {
    TopicPartition partition = new TopicPartition("orders", 0);
    Map<TopicPartition, List<ConsumerRecord<String, String>>> membership =
        singletonMap(
            partition, singletonList(new ConsumerRecord<>("orders", 0, 0, "key", "value")));
    ConsumerRecords<String, String> inner =
        new ConsumerRecords<String, String>(membership) {
          @Override
          public List<ConsumerRecord<String, String>> records(TopicPartition topicPartition) {
            assertThat(KafkaProcessingOwnershipUtil.isReadingMembership(this)).isTrue();
            if (failNestedRead) {
              throw new IllegalStateException("nested membership failure");
            }
            return super.records(topicPartition);
          }
        };
    ConsumerRecords<String, String> outer =
        new ConsumerRecords<String, String>(membership) {
          @Override
          public List<ConsumerRecord<String, String>> records(TopicPartition topicPartition) {
            assertThat(KafkaProcessingOwnershipUtil.isReadingMembership(this)).isTrue();
            assertThat(KafkaProcessingOwnershipUtil.isReadingMembership(inner)).isFalse();
            if (failNestedRead) {
              assertThatThrownBy(() -> KafkaProcessingOwnershipUtil.getRecords(inner))
                  .isInstanceOf(IllegalStateException.class)
                  .hasMessage("nested membership failure");
            } else {
              KafkaProcessingOwnershipUtil.getRecords(inner);
            }
            assertThat(KafkaProcessingOwnershipUtil.isReadingMembership(this)).isTrue();
            assertThat(KafkaProcessingOwnershipUtil.isReadingMembership(inner)).isFalse();
            return super.records(topicPartition);
          }
        };

    KafkaProcessingOwnershipUtil.getRecords(outer);

    assertThat(KafkaProcessingOwnershipUtil.isReadingMembership(outer)).isFalse();
    assertThat(KafkaProcessingOwnershipUtil.isReadingMembership(inner)).isFalse();
  }
}
