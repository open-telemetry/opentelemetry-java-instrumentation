/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kafkastreams.v0_11;

import static io.opentelemetry.javaagent.instrumentation.kafkaclients.v0_11.KafkaProcessingOwnershipUtil.rawProcessingEligibility;
import static java.util.Arrays.asList;
import static java.util.Collections.singletonList;
import static java.util.Collections.singletonMap;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaConsumerContext;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaConsumerContextUtil;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaInstrumenterFactory;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaProcessRequest;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.TracingList;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.javaagent.instrumentation.kafkaclients.v0_11.KafkaProcessingOwnershipUtil;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.util.List;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class KafkaStreamsSuppressionTest {

  @RegisterExtension
  static final LibraryInstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @Test
  @SuppressWarnings("removal")
  void pollMarksOnlyReturnedBatch() {
    ConsumerRecord<String, String> record = new ConsumerRecord<>("topic", 0, 0, "key", "value");
    TopicPartition partition = new TopicPartition("topic", 0);
    ConsumerRecords<String, String> records =
        new ConsumerRecords<>(singletonMap(partition, singletonList(record)));
    ConsumerRecords<String, String> unrelatedRecords =
        new ConsumerRecords<>(
            singletonMap(
                partition, singletonList(new ConsumerRecord<>("topic", 0, 1, "key", "other"))));
    KafkaProcessingOwnershipUtil.recordPoll(records);
    KafkaProcessingOwnershipUtil.recordPoll(unrelatedRecords);

    StreamThreadInstrumentation.PollRequestsAdvice.onExit(null, records);

    assertThat(rawProcessingEligibility(records).getAsBoolean()).isFalse();
    assertThat(KafkaConsumerContextUtil.getRawProcessingEligibility(record).getAsBoolean())
        .isFalse();
    assertThat(rawProcessingEligibility(unrelatedRecords).getAsBoolean()).isTrue();
  }

  @Test
  @SuppressWarnings("removal")
  void standbyUpdateMarksOnlyHandedOffRecordsWithoutTracingTheList() {
    ConsumerRecord<String, String> restoreRecord =
        new ConsumerRecord<>("topic", 0, 0, "key", "restore");
    ConsumerRecord<String, String> rawRecord = new ConsumerRecord<>("topic", 0, 1, "key", "raw");
    List<ConsumerRecord<String, String>> bothRecords = asList(restoreRecord, rawRecord);
    ConsumerRecords<String, String> records =
        new ConsumerRecords<>(singletonMap(new TopicPartition("topic", 0), bothRecords));
    KafkaProcessingOwnershipUtil.recordPoll(records);
    Instrumenter<KafkaProcessRequest, Void> instrumenter =
        new KafkaInstrumenterFactory(testing.getOpenTelemetry(), "test")
            .createConsumerProcessInstrumenter();
    KafkaConsumerContext context =
        KafkaConsumerContextUtil.create(Context.root(), "group", "client", null);
    List<ConsumerRecord<String, String>> restoreRecords =
        TracingList.wrap(
            singletonList(restoreRecord), instrumenter, rawProcessingEligibility(records), context);

    StandbyTaskInstrumentation.UpdateAdvice.onEnter(restoreRecords);
    restoreRecords.forEach(record -> {});

    assertThat(testing.spans()).isEmpty();
    TracingList.wrap(bothRecords, instrumenter, rawProcessingEligibility(records), context)
        .forEach(record -> {});
    assertThat(testing.spans()).extracting(SpanData::getName).containsExactly("process topic");
  }
}
