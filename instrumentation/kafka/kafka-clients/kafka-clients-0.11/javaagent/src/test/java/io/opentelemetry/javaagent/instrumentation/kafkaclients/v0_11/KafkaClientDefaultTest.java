/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kafkaclients.v0_11;

import static io.opentelemetry.instrumentation.testing.junit.messaging.KafkaMessagingMetricsAssertions.assertProcessMetrics;
import static io.opentelemetry.instrumentation.testing.junit.messaging.KafkaMessagingMetricsAssertions.assertProcessMetricsWithConsumedMessages;
import static io.opentelemetry.instrumentation.testing.junit.messaging.KafkaMessagingMetricsAssertions.assertReceiveMetrics;
import static io.opentelemetry.instrumentation.testing.junit.messaging.KafkaMessagingMetricsAssertions.assertSendMetrics;
import static io.opentelemetry.instrumentation.testing.junit.messaging.KafkaMessagingMetricsAssertions.assertTotalConsumedMessages;
import static io.opentelemetry.instrumentation.testing.util.TelemetryDataUtil.orderByRootSpanKind;
import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Arrays.asList;
import static java.util.Collections.singletonList;
import static java.util.concurrent.TimeUnit.SECONDS;

import io.opentelemetry.api.impl.InstrumentationUtil;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaClientBaseTest;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaClientPropagationBaseTest;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.TraceAssert;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.time.Duration;
import java.util.Iterator;
import java.util.List;
import java.util.ListIterator;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class KafkaClientDefaultTest extends KafkaClientPropagationBaseTest {

  private static final boolean RECEIVE_TELEMETRY =
      Boolean.getBoolean(
          "otel.instrumentation.common.messaging.experimental.receive-telemetry.enabled");

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @DisplayName("test kafka produce and consume")
  @ParameterizedTest(name = "{index} => test headers: {0}")
  @ValueSource(booleans = {true, false})
  void testKafkaProducerAndConsumerSpan(boolean testHeaders) throws Exception {
    String greeting = "Hello Kafka!";
    testing.runWithSpan(
        "parent",
        () -> {
          ProducerRecord<Integer, String> producerRecord =
              new ProducerRecord<>(SHARED_TOPIC, 10, greeting);
          if (testHeaders) {
            producerRecord.headers().add("Test-Message-Header", "test".getBytes(UTF_8));
            producerRecord.headers().add("Uncaptured-Header", "password".getBytes(UTF_8));
          }
          producer
              .send(
                  producerRecord,
                  (meta, ex) -> {
                    if (ex == null) {
                      testing.runWithSpan("producer callback", () -> {});
                    } else {
                      testing.runWithSpan("producer exception: " + ex, () -> {});
                    }
                  })
              .get(5, SECONDS);
        });

    awaitUntilConsumerIsReady();
    ConsumerRecords<?, ?> records = poll(Duration.ofSeconds(5));
    assertThat(records.count()).isEqualTo(1);

    // iterate over records to generate spans
    for (ConsumerRecord<?, ?> record : records) {
      testing.runWithSpan(
          "processing",
          () -> {
            assertThat(record.key()).isEqualTo(10);
            assertThat(record.value()).isEqualTo(greeting);
          });
    }
    AtomicReference<SpanData> producerSpan = new AtomicReference<>();
    waitAndAssertTraces(
        SpanKind.INTERNAL,
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("parent").hasKind(SpanKind.INTERNAL).hasNoParent(),
                span -> {
                  span.hasName("send " + SHARED_TOPIC)
                      .hasKind(SpanKind.PRODUCER)
                      .hasParent(trace.getSpan(0))
                      .hasAttributesSatisfyingExactly(sendAttributes("10", greeting, testHeaders));
                  producerSpan.set(span.actual());
                },
                span ->
                    span.hasName("process " + SHARED_TOPIC)
                        .hasKind(SpanKind.CONSUMER)
                        .hasParent(trace.getSpan(1))
                        .hasAttributesSatisfyingExactly(
                            processAttributes("10", greeting, testHeaders, false)),
                span -> span.hasName("processing").hasParent(trace.getSpan(2)),
                span ->
                    span.hasName("producer callback")
                        .hasKind(SpanKind.INTERNAL)
                        .hasParent(trace.getSpan(0))),
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("poll " + SHARED_TOPIC)
                    .hasKind(SpanKind.CLIENT)
                    .hasNoParent()
                    .hasLinks(receiveRecordLink(producerSpan.get()))
                    .hasAttributesSatisfyingExactly(receiveAttributes(testHeaders))));
    assertMessagingMetrics();
  }

  private static void assertMessagingMetrics() {
    String instrumentationName = "io.opentelemetry.kafka-clients-0.11";
    String group = testLatestDeps() ? "test" : null;
    assertSendMetrics(testing, instrumentationName, SHARED_TOPIC, "0", 1, null);
    if (RECEIVE_TELEMETRY) {
      assertReceiveMetrics(testing, instrumentationName, SHARED_TOPIC, group, "0", 1, 1, null);
      assertProcessMetrics(testing, instrumentationName, SHARED_TOPIC, group, "0", 1, null);
    } else {
      assertProcessMetricsWithConsumedMessages(
          testing, instrumentationName, SHARED_TOPIC, group, "0", 1, 1, null);
    }
    assertTotalConsumedMessages(testing, instrumentationName, 1);
  }

  @Test
  void suppressedPollAlsoSuppressesDeferredProcessing() throws Exception {
    producer.send(new ProducerRecord<>(SHARED_TOPIC, "message")).get(5, SECONDS);
    awaitUntilConsumerIsReady();

    AtomicReference<ConsumerRecords<?, ?>> polled = new AtomicReference<>();
    testing.runWithSpan(
        "poll parent",
        () ->
            InstrumentationUtil.suppressInstrumentation(
                () -> polled.set(poll(Duration.ofSeconds(5)))));

    ConsumerRecords<?, ?> records = polled.get();
    assertThat(records.count()).isEqualTo(1);
    records.forEach(record -> testing.runWithSpan("work", () -> {}));

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("send " + SHARED_TOPIC).hasKind(SpanKind.PRODUCER).hasNoParent()),
        trace ->
            trace.hasSpansSatisfyingExactly(span -> span.hasName("poll parent").hasNoParent()),
        trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("work").hasNoParent()));
  }

  @Test
  void testReceiveDoesNotParentProcessSpan() throws Exception {
    producer.send(new ProducerRecord<>(SHARED_TOPIC, 10, "Hello Kafka!")).get(5, SECONDS);

    awaitUntilConsumerIsReady();
    ConsumerRecords<?, ?> records = poll(Duration.ofSeconds(5));
    assertThat(records.count()).isEqualTo(1);

    for (ConsumerRecord<?, ?> ignored : records) {
      testing.runWithSpan("processing", () -> {});
    }

    AtomicReference<SpanData> producerSpan = new AtomicReference<>();
    waitAndAssertTraces(
        SpanKind.PRODUCER,
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> {
                  span.hasName("send " + SHARED_TOPIC).hasKind(SpanKind.PRODUCER).hasNoParent();
                  producerSpan.set(span.actual());
                },
                span ->
                    span.hasName("process " + SHARED_TOPIC)
                        .hasKind(SpanKind.CONSUMER)
                        .hasParent(trace.getSpan(0)),
                span -> span.hasName("processing").hasParent(trace.getSpan(1))),
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("poll " + SHARED_TOPIC).hasKind(SpanKind.CLIENT).hasNoParent()));
  }

  @Test
  void testAbandonedIteratorDoesNotParentNextProcessSpan() throws Exception {
    producer.send(new ProducerRecord<>(SHARED_TOPIC, "first")).get(5, SECONDS);
    awaitUntilConsumerIsReady();
    testing.runWithSpan(
        "parent",
        () -> {
          ConsumerRecords<?, ?> firstRecords = poll(Duration.ofSeconds(5));
          Iterator<? extends ConsumerRecord<?, ?>> firstIterator = firstRecords.iterator();
          assertThat(firstIterator.hasNext()).isTrue();
          firstIterator.next();

          try (Scope ignored = Context.root().makeCurrent()) {
            producer.send(new ProducerRecord<>(SHARED_TOPIC, "second")).get(5, SECONDS);
          }
          ConsumerRecords<?, ?> secondRecords = poll(Duration.ofSeconds(5));
          assertThat(secondRecords).isNotSameAs(firstRecords);
          Iterator<? extends ConsumerRecord<?, ?>> secondIterator = secondRecords.iterator();
          assertThat(secondIterator.hasNext()).isTrue();
          secondIterator.next();
          assertThat(secondIterator.hasNext()).isFalse();
          assertThat(firstIterator.hasNext()).isFalse();
        });

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("send " + SHARED_TOPIC).hasNoParent()),
        trace -> {
          if (RECEIVE_TELEMETRY) {
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("parent").hasNoParent(),
                span -> span.hasName("poll " + SHARED_TOPIC).hasParent(trace.getSpan(0)),
                span -> span.hasName("process " + SHARED_TOPIC).hasParent(trace.getSpan(0)),
                span -> span.hasName("poll " + SHARED_TOPIC).hasParent(trace.getSpan(0)),
                span -> span.hasName("process " + SHARED_TOPIC).hasParent(trace.getSpan(0)));
          } else {
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("parent").hasNoParent(),
                span -> span.hasName("process " + SHARED_TOPIC).hasParent(trace.getSpan(0)),
                span -> span.hasName("process " + SHARED_TOPIC).hasParent(trace.getSpan(0)));
          }
        },
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("send " + SHARED_TOPIC).hasNoParent()));
  }

  @DisplayName("test pass through tombstone")
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void testPassThroughTombstone(boolean testHeaders) throws Exception {
    ProducerRecord<Integer, String> producerRecord = new ProducerRecord<>(SHARED_TOPIC, null);
    if (testHeaders) {
      producerRecord.headers().add("Test-Message-Header", "test".getBytes(UTF_8));
    }
    producer.send(producerRecord).get(5, SECONDS);
    awaitUntilConsumerIsReady();
    ConsumerRecords<?, ?> records = poll(Duration.ofSeconds(5));
    assertThat(records.count()).isEqualTo(1);

    // iterate over records to generate spans
    for (ConsumerRecord<?, ?> record : records) {
      assertThat(record.value()).isNull();
      assertThat(record.key()).isNull();
    }

    AtomicReference<SpanData> producerSpan = new AtomicReference<>();
    waitAndAssertTraces(
        SpanKind.PRODUCER,
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> {
                  span.hasName("send " + SHARED_TOPIC)
                      .hasKind(SpanKind.PRODUCER)
                      .hasNoParent()
                      .hasAttributesSatisfyingExactly(sendAttributes(null, null, testHeaders));
                  producerSpan.set(span.actual());
                },
                span ->
                    span.hasName("process " + SHARED_TOPIC)
                        .hasKind(SpanKind.CONSUMER)
                        .hasParent(trace.getSpan(0))
                        .hasAttributesSatisfyingExactly(
                            processAttributes(null, null, testHeaders, false))),
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("poll " + SHARED_TOPIC)
                    .hasKind(SpanKind.CLIENT)
                    .hasNoParent()
                    .hasAttributesSatisfyingExactly(receiveAttributes(testHeaders))));
  }

  @ParameterizedTest
  @DisplayName("test records(TopicPartition) kafka consume")
  @ValueSource(booleans = {true, false})
  void testRecordsWithTopicPartitionKafkaConsume(boolean testListIterator) throws Exception {
    String greeting = "Hello from MockConsumer!";
    producer.send(new ProducerRecord<>(SHARED_TOPIC, PARTITION, null, greeting)).get(5, SECONDS);

    testing.waitForTraces(1);

    awaitUntilConsumerIsReady();
    ConsumerRecords<?, ?> consumerRecords = poll(Duration.ofSeconds(5));
    List<? extends ConsumerRecord<?, ?>> recordsInPartition =
        consumerRecords.records(KafkaClientBaseTest.TOPIC_PARTITION);
    assertThat(recordsInPartition).hasSize(1);

    // iterate over records to generate spans
    if (testListIterator) {
      for (ListIterator<? extends ConsumerRecord<?, ?>> iterator =
              recordsInPartition.listIterator();
          iterator.hasNext(); ) {
        ConsumerRecord<?, ?> record = iterator.next();
        assertThat(record.value()).isEqualTo(greeting);
        assertThat(record.key()).isNull();
      }
    } else {
      for (ConsumerRecord<?, ?> record : recordsInPartition) {
        assertThat(record.value()).isEqualTo(greeting);
        assertThat(record.key()).isNull();
      }
    }
    AtomicReference<SpanData> producerSpan = new AtomicReference<>();
    waitAndAssertTraces(
        SpanKind.PRODUCER,
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> {
                  span.hasName("send " + SHARED_TOPIC)
                      .hasKind(SpanKind.PRODUCER)
                      .hasNoParent()
                      .hasAttributesSatisfyingExactly(sendAttributes(null, greeting, false));
                  producerSpan.set(span.actual());
                },
                span ->
                    span.hasName("process " + SHARED_TOPIC)
                        .hasKind(SpanKind.CONSUMER)
                        .hasParent(trace.getSpan(0))
                        .hasAttributesSatisfyingExactly(
                            processAttributes(null, greeting, false, false))),
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("poll " + SHARED_TOPIC)
                    .hasKind(SpanKind.CLIENT)
                    .hasNoParent()
                    .hasAttributesSatisfyingExactly(receiveAttributes(false))));
  }

  @DisplayName("test kafka null header")
  @Test
  void testKafkaHeaderNull() throws Exception {
    String greeting = "Hello Kafka with null header!";
    testing.runWithSpan(
        "parent",
        () -> {
          ProducerRecord<Integer, String> producerRecord =
              new ProducerRecord<>(SHARED_TOPIC, 10, greeting);
          producerRecord.headers().add("Test-Message-Header", null);
          producer
              .send(
                  producerRecord,
                  (meta, ex) -> {
                    if (ex == null) {
                      testing.runWithSpan("producer callback", () -> {});
                    } else {
                      testing.runWithSpan("producer exception: " + ex, () -> {});
                    }
                  })
              .get(5, SECONDS);
        });

    awaitUntilConsumerIsReady();
    ConsumerRecords<?, ?> records = poll(Duration.ofSeconds(5));
    assertThat(records.count()).isEqualTo(1);

    for (ConsumerRecord<?, ?> record : records) {
      testing.runWithSpan(
          "processing",
          () -> {
            assertThat(record.key()).isEqualTo(10);
            assertThat(record.value()).isEqualTo(greeting);
            assertThat(record.headers().lastHeader("Test-Message-Header").value()).isNull();
          });
    }
    AtomicReference<SpanData> producerSpan = new AtomicReference<>();
    waitAndAssertTraces(
        SpanKind.INTERNAL,
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("parent").hasKind(SpanKind.INTERNAL).hasNoParent(),
                span -> {
                  span.hasName("send " + SHARED_TOPIC)
                      .hasKind(SpanKind.PRODUCER)
                      .hasParent(trace.getSpan(0))
                      .hasAttributesSatisfyingExactly(sendAttributes("10", greeting, false));
                  producerSpan.set(span.actual());
                },
                span ->
                    span.hasName("process " + SHARED_TOPIC)
                        .hasKind(SpanKind.CONSUMER)
                        .hasParent(trace.getSpan(1))
                        .hasAttributesSatisfyingExactly(
                            processAttributes("10", greeting, false, false)),
                span -> span.hasName("processing").hasParent(trace.getSpan(2)),
                span ->
                    span.hasName("producer callback")
                        .hasKind(SpanKind.INTERNAL)
                        .hasParent(trace.getSpan(0))),
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("poll " + SHARED_TOPIC)
                    .hasKind(SpanKind.CLIENT)
                    .hasNoParent()
                    .hasAttributesSatisfyingExactly(receiveAttributes(false))));
  }

  private static void waitAndAssertTraces(
      SpanKind producerRootKind,
      Consumer<TraceAssert> producerTrace,
      Consumer<TraceAssert> receiveTrace) {
    testing.waitAndAssertSortedTraces(
        orderByRootSpanKind(producerRootKind, SpanKind.CLIENT),
        RECEIVE_TELEMETRY ? asList(producerTrace, receiveTrace) : singletonList(producerTrace));
  }
}
