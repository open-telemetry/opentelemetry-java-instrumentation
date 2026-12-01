/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kafkaclients.v0_11;

import static io.opentelemetry.instrumentation.testing.util.TelemetryDataUtil.orderByRootSpanKind;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static java.util.Collections.singletonList;
import static java.util.Collections.singletonMap;
import static java.util.concurrent.TimeUnit.SECONDS;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaClientBaseTest;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.TraceAssert;
import java.time.Duration;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerInterceptor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class KafkaProcessingOwnershipTest extends KafkaClientBaseTest {

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Override
  public Map<String, Object> consumerProps() {
    Map<String, Object> props = super.consumerProps();
    props.put(
        ConsumerConfig.INTERCEPTOR_CLASSES_CONFIG, ReentrantMembershipInterceptor.class.getName());
    return props;
  }

  @Test
  void membershipReadDoesNotSuppressAnotherBatchPartitionTraversal() throws Exception {
    awaitUntilConsumerIsReady();
    producer.send(new ProducerRecord<>(SHARED_TOPIC, 10, "outer")).get(5, SECONDS);
    ConsumerRecords<Integer, String> records = poll(Duration.ofSeconds(5));
    assertThat(records.count()).isEqualTo(1);

    for (ConsumerRecord<Integer, String> record : records.records(TOPIC_PARTITION)) {
      testing.runWithSpan("outer processing", () -> assertThat(record.value()).isEqualTo("outer"));
    }

    Consumer<TraceAssert> independentTrace =
        trace ->
            trace.hasSpansSatisfyingExactly(
                span ->
                    span.hasName("process independent").hasKind(SpanKind.CONSUMER).hasNoParent(),
                span -> span.hasName("independent processing").hasParent(trace.getSpan(0)));
    Consumer<TraceAssert> producerTrace =
        trace ->
            trace.hasSpansSatisfyingExactly(
                span ->
                    span.hasName("send " + SHARED_TOPIC).hasKind(SpanKind.PRODUCER).hasNoParent(),
                span ->
                    span.hasName("process " + SHARED_TOPIC)
                        .hasKind(SpanKind.CONSUMER)
                        .hasParent(trace.getSpan(0)),
                span -> span.hasName("outer processing").hasParent(trace.getSpan(1)));
    if (Boolean.getBoolean(
        "otel.instrumentation.common.messaging.experimental.receive-telemetry.enabled")) {
      testing.waitAndAssertSortedTraces(
          orderByRootSpanKind(SpanKind.PRODUCER, SpanKind.CONSUMER, SpanKind.CLIENT),
          producerTrace,
          independentTrace,
          trace ->
              trace.hasSpansSatisfyingExactly(span ->
                  span.hasName("poll " + SHARED_TOPIC).hasKind(SpanKind.CLIENT).hasNoParent()));
    } else {
      testing.waitAndAssertSortedTraces(
          orderByRootSpanKind(SpanKind.PRODUCER, SpanKind.CONSUMER),
          producerTrace,
          independentTrace);
    }
  }

  public static class ReentrantMembershipInterceptor
      implements ConsumerInterceptor<Integer, String> {

    @Override
    @SuppressWarnings("removal")
    public ConsumerRecords<Integer, String> onConsume(ConsumerRecords<Integer, String> records) {
      if (records.isEmpty()) {
        return records;
      }

      TopicPartition independentPartition = new TopicPartition("independent", 0);
      ConsumerRecords<Integer, String> independent =
          new ConsumerRecords<>(
              singletonMap(
                  independentPartition,
                  singletonList(new ConsumerRecord<>("independent", 0, 0, 20, "independent"))));
      Map<TopicPartition, List<ConsumerRecord<Integer, String>>> membership = new HashMap<>();
      for (TopicPartition partition : records.partitions()) {
        membership.put(partition, new ArrayList<>(records.records(partition)));
      }
      return new ConsumerRecords<>(
          new AbstractMap<TopicPartition, List<ConsumerRecord<Integer, String>>>() {
            private boolean traversed;

            @Override
            public List<ConsumerRecord<Integer, String>> get(Object key) {
              if (!traversed) {
                traversed = true;
                // Poll advice reads this map while collecting the returned batch's membership.
                for (ConsumerRecord<Integer, String> record :
                    independent.records(independentPartition)) {
                  testing.runWithSpan(
                      "independent processing",
                      () -> assertThat(record.value()).isEqualTo("independent"));
                }
              }
              return membership.get(key);
            }

            @Override
            public Set<Entry<TopicPartition, List<ConsumerRecord<Integer, String>>>> entrySet() {
              return membership.entrySet();
            }
          });
    }

    @Override
    public void onCommit(Map<TopicPartition, OffsetAndMetadata> offsets) {}

    @Override
    public void close() {}

    @Override
    public void configure(Map<String, ?> configs) {}
  }
}
