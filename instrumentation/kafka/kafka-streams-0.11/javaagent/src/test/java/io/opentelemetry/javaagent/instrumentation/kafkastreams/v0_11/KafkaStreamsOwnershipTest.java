/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kafkastreams.v0_11;

import static io.opentelemetry.instrumentation.testing.util.TelemetryDataUtil.orderByRootSpanName;
import static java.util.Arrays.asList;
import static java.util.Collections.singletonList;
import static java.util.Collections.singletonMap;
import static java.util.concurrent.TimeUnit.SECONDS;
import static java.util.stream.Collectors.toList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.sdk.testing.assertj.TraceAssert;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerInterceptor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.IntegerDeserializer;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.streams.KafkaStreams;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.processor.WallclockTimestampExtractor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class KafkaStreamsOwnershipTest extends KafkaStreamsBaseTest {

  private static final boolean RECEIVE_TELEMETRY =
      Boolean.getBoolean(
          "otel.instrumentation.common.messaging.experimental.receive-telemetry.enabled");

  private String inputTopic;

  @BeforeEach
  void createInputTopic() throws Exception {
    inputTopic = "ownership-" + UUID.randomUUID();
    try (AdminClient adminClient = AdminClient.create(producerProps(kafka.getBootstrapServers()))) {
      adminClient
          .createTopics(singletonList(new NewTopic(inputTopic, 1, (short) 1)))
          .all()
          .get(10, SECONDS);
    }
  }

  @Test
  void nestedRawKafkaProcessingIsSuppressed() throws Exception {
    KafkaStreamsReflectionUtil.StreamBuilder streamBuilder =
        KafkaStreamsReflectionUtil.createBuilder();
    KStream<Integer, String> values =
        streamBuilder.stream(inputTopic)
            .mapValues(value -> {
              ConsumerRecords<Integer, String> nestedRecords =
                  records("nested-topic", value.toLowerCase(Locale.ROOT));
              for (ConsumerRecord<Integer, String> ignored : nestedRecords) {
                // Raw iteration within the Streams Process scope must not start another span.
              }
              return value;
            });

    KafkaStreams streams =
        streamBuilder.createStreams(values, streamsConfig("ownership-success"), STREAM_PROCESSED);
    cleanup.deferCleanup(() -> streams.close());
    streams.start();
    testing.clearData();

    producer.send(new ProducerRecord<>(inputTopic, 10, "VALUE"));

    await()
        .atMost(Duration.ofSeconds(30))
        .untilAsserted(() -> onlySpan("io.opentelemetry.kafka-streams-0.11", inputTopic));
    assertThat(testing.spans())
        .filteredOn(span -> span.getName().equals("process nested-topic"))
        .isEmpty();
  }

  @Test
  void interceptorsInspectAndReplaceOwnedRecordsWithoutSuppressingIndependentConsumer()
      throws Exception {
    String rawTopic = inputTopic + "-raw";
    try (AdminClient adminClient = AdminClient.create(producerProps(kafka.getBootstrapServers()))) {
      adminClient
          .createTopics(singletonList(new NewTopic(rawTopic, 1, (short) 1)))
          .all()
          .get(10, SECONDS);
    }

    Properties consumerConfig = new Properties();
    consumerConfig.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
    consumerConfig.put(ConsumerConfig.GROUP_ID_CONFIG, rawTopic);
    consumerConfig.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, IntegerDeserializer.class);
    consumerConfig.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
    KafkaConsumer<Integer, String> rawConsumer = new KafkaConsumer<>(consumerConfig);
    cleanup.deferCleanup(rawConsumer);
    rawConsumer.assign(singletonList(new TopicPartition(rawTopic, 0)));
    rawConsumer.seekToBeginning(singletonList(new TopicPartition(rawTopic, 0)));
    producer.send(new ProducerRecord<>(rawTopic, 1, "raw")).get(10, SECONDS);

    FutureTask<ConsumerRecords<Integer, String>> callback =
        new FutureTask<>(() -> {
          AtomicReference<ConsumerRecords<Integer, String>> records = new AtomicReference<>();
          await()
              .pollInSameThread()
              .atMost(Duration.ofSeconds(10))
              .until(() -> {
                records.set(KafkaStreamsReflectionUtil.poll(rawConsumer, Duration.ofMillis(100)));
                return !records.get().isEmpty();
              });
          records.get().forEach(record -> testing.runWithSpan("callback", () -> {}));
          return records.get();
        });
    Properties config = streamsConfig("ownership-poll-callback-" + UUID.randomUUID());
    config.put(
        StreamsConfig.DEFAULT_TIMESTAMP_EXTRACTOR_CLASS_CONFIG, WallclockTimestampExtractor.class);
    config.put(
        StreamsConfig.consumerPrefix(ConsumerConfig.INTERCEPTOR_CLASSES_CONFIG),
        asList(
            PollCallbackInterceptor.class.getName(),
            ReplacementInspectingInterceptor.class.getName()));
    config.put(StreamsConfig.consumerPrefix("test.poll-callback"), callback);
    CountDownLatch processed = new CountDownLatch(1);
    KafkaStreamsReflectionUtil.StreamBuilder streamBuilder =
        KafkaStreamsReflectionUtil.createBuilder();
    KStream<Integer, String> values =
        streamBuilder.stream(inputTopic)
            .mapValues(value -> {
              processed.countDown();
              return value;
            });
    KafkaStreams streams = streamBuilder.createStreams(values, config, STREAM_PROCESSED);
    cleanup.deferCleanup(() -> streams.close());
    streams.start();
    producer.send(new ProducerRecord<>(inputTopic, 1, "framework")).get(10, SECONDS);

    ConsumerRecords<Integer, String> nestedRecords = callback.get(30, SECONDS);
    assertThat(processed.await(30, SECONDS)).isTrue();
    nestedRecords.forEach(record -> testing.runWithSpan("after", () -> {}));

    List<Consumer<TraceAssert>> assertions = new ArrayList<>();
    assertions.add(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("send " + rawTopic).hasNoParent(),
            span ->
                span.hasName("process " + rawTopic)
                    .hasKind(SpanKind.CONSUMER)
                    .hasParent(trace.getSpan(0)),
            span -> span.hasName("callback").hasParent(trace.getSpan(1)),
            span ->
                span.hasName("process " + rawTopic)
                    .hasKind(SpanKind.CONSUMER)
                    .hasParent(trace.getSpan(0)),
            span -> span.hasName("after").hasParent(trace.getSpan(3))));
    assertions.add(trace -> {
      trace.hasSpansSatisfyingExactly(
          span -> span.hasName("send " + inputTopic).hasNoParent(),
          span -> span.hasName("process " + inputTopic).hasParent(trace.getSpan(0)),
          span -> span.hasName("send " + STREAM_PROCESSED).hasParent(trace.getSpan(1)));
      assertThat(trace.getSpan(1).getInstrumentationScopeInfo().getName())
          .isEqualTo("io.opentelemetry.kafka-streams-0.11");
    });
    if (RECEIVE_TELEMETRY) {
      assertions.add(trace ->
          trace.hasSpansSatisfyingExactly(span -> span.hasName("poll " + rawTopic).hasNoParent()));
      assertions.add(trace ->
          trace.hasSpansSatisfyingExactly(
              span -> span.hasName("poll " + inputTopic).hasNoParent()));
    }
    for (String interceptor : asList("first", "second")) {
      for (String access : asList("peek", "iterator", "list", "list iterator", "after")) {
        String probe = interceptor + " " + access;
        assertions.add(
            trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName(probe).hasNoParent()));
      }
    }
    testing.waitAndAssertSortedTraces(
        orderByRootSpanName(
            "send " + rawTopic,
            "send " + inputTopic,
            "poll " + rawTopic,
            "poll " + inputTopic,
            "first peek",
            "first iterator",
            "first list",
            "first list iterator",
            "first after",
            "second peek",
            "second iterator",
            "second list",
            "second list iterator",
            "second after"),
        assertions);
  }

  @Test
  void taskFailureEndsProcessSpanWithError() throws Exception {
    CountDownLatch invoked = new CountDownLatch(1);
    KafkaStreamsReflectionUtil.StreamBuilder streamBuilder =
        KafkaStreamsReflectionUtil.createBuilder();
    KStream<Integer, String> values =
        streamBuilder.stream(inputTopic)
            .mapValues(value -> {
              invoked.countDown();
              throw new IllegalStateException("test failure");
            });

    KafkaStreams streams =
        streamBuilder.createStreams(values, streamsConfig("ownership-failure"), STREAM_PROCESSED);
    cleanup.deferCleanup(() -> streams.close());
    streams.start();
    testing.clearData();

    producer.send(new ProducerRecord<>(inputTopic, 11, "VALUE"));
    assertThat(invoked.await(30, SECONDS)).isTrue();

    await()
        .dontCatchUncaughtExceptions()
        .atMost(Duration.ofSeconds(30))
        .untilAsserted(() ->
            assertThat(onlySpan("io.opentelemetry.kafka-streams-0.11", inputTopic).getStatus())
                .extracting(status -> status.getStatusCode())
                .isEqualTo(StatusCode.ERROR));
  }

  private static Properties streamsConfig(String applicationId) {
    Properties config = new Properties();
    config.putAll(producerProps(kafka.getBootstrapServers()));
    config.put(StreamsConfig.APPLICATION_ID_CONFIG, applicationId);
    config.put(StreamsConfig.DEFAULT_KEY_SERDE_CLASS_CONFIG, Serdes.Integer().getClass().getName());
    config.put(
        StreamsConfig.DEFAULT_VALUE_SERDE_CLASS_CONFIG, Serdes.String().getClass().getName());
    return config;
  }

  @SuppressWarnings("removal")
  private static ConsumerRecords<Integer, String> records(String topic, String value) {
    TopicPartition partition = new TopicPartition(topic, 0);
    ConsumerRecord<Integer, String> record = new ConsumerRecord<>(topic, 0, 0, 1, value);
    return new ConsumerRecords<>(singletonMap(partition, singletonList(record)));
  }

  private static SpanData onlySpan(String instrumentationName, String topic) {
    String spanName = "process " + topic;
    List<SpanData> spans =
        testing.spans().stream()
            .filter(
                span -> span.getInstrumentationScopeInfo().getName().equals(instrumentationName))
            .filter(span -> span.getName().equals(spanName))
            .collect(toList());
    assertThat(spans).hasSize(1);
    return spans.get(0);
  }

  private static void inspectOwnedRecords(
      ConsumerRecords<byte[], byte[]> records, String interceptor) {
    Iterator<ConsumerRecord<byte[], byte[]>> iterator = records.iterator();
    assertThat(iterator.hasNext()).isTrue();
    testing.runWithSpan(interceptor + " peek", () -> {});
    while (iterator.hasNext()) {
      iterator.next();
      testing.runWithSpan(interceptor + " iterator", () -> {});
    }
    TopicPartition partition = records.partitions().iterator().next();
    List<ConsumerRecord<byte[], byte[]>> partitionRecords = records.records(partition);
    assertThat(partitionRecords.get(0).topic()).isEqualTo(partition.topic());
    testing.runWithSpan(interceptor + " list", () -> {});
    for (ConsumerRecord<byte[], byte[]> ignored : partitionRecords) {
      testing.runWithSpan(interceptor + " list iterator", () -> {});
    }
    testing.runWithSpan(interceptor + " after", () -> {});
  }

  @SuppressWarnings("removal")
  private static ConsumerRecords<byte[], byte[]> replacementRecords(
      ConsumerRecords<byte[], byte[]> records) {
    Map<TopicPartition, List<ConsumerRecord<byte[], byte[]>>> replacement = new HashMap<>();
    for (TopicPartition partition : records.partitions()) {
      List<ConsumerRecord<byte[], byte[]>> copies = new ArrayList<>();
      for (ConsumerRecord<byte[], byte[]> record : records.records(partition)) {
        ConsumerRecord<byte[], byte[]> copy =
            new ConsumerRecord<>(
                record.topic(), record.partition(), record.offset(), record.key(), record.value());
        record.headers().forEach(copy.headers()::add);
        copies.add(copy);
      }
      replacement.put(partition, copies);
    }
    return new ConsumerRecords<>(replacement);
  }

  public static class PollCallbackInterceptor implements ConsumerInterceptor<byte[], byte[]> {
    private Runnable callback;

    @Override
    public void configure(Map<String, ?> configs) {
      callback = (Runnable) configs.get("test.poll-callback");
    }

    @Override
    public ConsumerRecords<byte[], byte[]> onConsume(ConsumerRecords<byte[], byte[]> records) {
      if (!records.isEmpty()) {
        inspectOwnedRecords(records, "first");
        callback.run();
        return replacementRecords(records);
      }
      return records;
    }

    @Override
    public void onCommit(Map<TopicPartition, OffsetAndMetadata> offsets) {}

    @Override
    public void close() {}
  }

  public static class ReplacementInspectingInterceptor
      implements ConsumerInterceptor<byte[], byte[]> {
    @Override
    public void configure(Map<String, ?> configs) {}

    @Override
    public ConsumerRecords<byte[], byte[]> onConsume(ConsumerRecords<byte[], byte[]> records) {
      if (!records.isEmpty()) {
        inspectOwnedRecords(records, "second");
      }
      return records;
    }

    @Override
    public void onCommit(Map<TopicPartition, OffsetAndMetadata> offsets) {}

    @Override
    public void close() {}
  }
}
