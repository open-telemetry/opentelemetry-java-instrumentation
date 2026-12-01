/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kafkaconnect.v2_6;

import static io.opentelemetry.instrumentation.testing.util.TelemetryDataUtil.orderByRootSpanName;
import static java.util.Arrays.asList;
import static java.util.Collections.singletonList;
import static java.util.Collections.singletonMap;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.TraceAssert;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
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
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.MockMakers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

class KafkaConnectPollOwnershipTest {

  private static final boolean RECEIVE_TELEMETRY =
      Boolean.getBoolean(
          "otel.instrumentation.common.messaging.experimental.receive-telemetry.enabled");

  @RegisterExtension
  static final AgentInstrumentationExtension testing = AgentInstrumentationExtension.create();

  @RegisterExtension static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  private static KafkaContainer kafka;

  @BeforeAll
  static void startKafka() {
    kafka =
        new KafkaContainer(DockerImageName.parse("apache/kafka:3.8.0"))
            .withEnv("KAFKA_HEAP_OPTS", "-Xmx256m");
    kafka.start();
    cleanup.deferAfterAll(kafka::stop);
  }

  @Test
  void interceptorsInspectAndReplaceOwnedRecordsWithoutSuppressingIndependentConsumer()
      throws Exception {
    String topic = "connect-ownership-" + UUID.randomUUID();
    String rawTopic = topic + "-raw";
    try (AdminClient admin = AdminClient.create(clientProperties())) {
      admin
          .createTopics(
              asList(new NewTopic(topic, 1, (short) 1), new NewTopic(rawTopic, 1, (short) 1)))
          .all()
          .get(10, SECONDS);
    }

    Properties producerProperties = clientProperties();
    producerProperties.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class);
    producerProperties.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class);
    try (KafkaProducer<byte[], byte[]> producer = new KafkaProducer<>(producerProperties);
        KafkaConsumer<byte[], byte[]> rawConsumer = new KafkaConsumer<>(consumerProperties())) {
      TopicPartition rawPartition = new TopicPartition(rawTopic, 0);
      rawConsumer.assign(singletonList(rawPartition));
      rawConsumer.seekToBeginning(singletonList(rawPartition));
      producer.send(new ProducerRecord<>(rawTopic, new byte[] {1})).get(10, SECONDS);
      producer.send(new ProducerRecord<>(topic, new byte[] {2})).get(10, SECONDS);

      FutureTask<ConsumerRecords<byte[], byte[]>> callback =
          new FutureTask<>(() -> {
            AtomicReference<ConsumerRecords<byte[], byte[]>> records = new AtomicReference<>();
            await()
                .pollInSameThread()
                .atMost(Duration.ofSeconds(10))
                .until(() -> {
                  records.set(rawConsumer.poll(Duration.ofMillis(100)));
                  return !records.get().isEmpty();
                });
            records.get().forEach(record -> testing.runWithSpan("callback", () -> {}));
            return records.get();
          });
      Properties ownedProperties = consumerProperties();
      ownedProperties.put(
          ConsumerConfig.INTERCEPTOR_CLASSES_CONFIG,
          asList(
              ReplacingInterceptor.class.getName(),
              ReplacementInspectingInterceptor.class.getName()));
      ownedProperties.put("test.poll-callback", callback);
      try (KafkaConsumer<byte[], byte[]> ownedConsumer = new KafkaConsumer<>(ownedProperties)) {
        TopicPartition partition = new TopicPartition(topic, 0);
        ownedConsumer.assign(singletonList(partition));
        ownedConsumer.seekToBeginning(singletonList(partition));
        Object worker = workerSinkTask(ownedConsumer);
        Method pollConsumer =
            Class.forName("org.apache.kafka.connect.runtime.WorkerSinkTask")
                .getDeclaredMethod("pollConsumer", long.class);
        pollConsumer.setAccessible(true);
        AtomicReference<ConsumerRecords<byte[], byte[]>> ownedRecords = new AtomicReference<>();
        await()
            .pollInSameThread()
            .atMost(Duration.ofSeconds(30))
            .until(() -> {
              ownedRecords.set(pollConsumer(worker, pollConsumer));
              return !ownedRecords.get().isEmpty();
            });
        ownedRecords.get().forEach(record -> testing.runWithSpan("framework after", () -> {}));
        callback.get(10, SECONDS).forEach(record -> testing.runWithSpan("after", () -> {}));
      }
    }

    List<String> roots = new ArrayList<>(asList("send " + rawTopic, "send " + topic));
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
    assertions.add(trace ->
        trace.hasSpansSatisfyingExactly(span -> span.hasName("send " + topic).hasNoParent()));
    if (RECEIVE_TELEMETRY) {
      for (String receivedTopic : asList(rawTopic, topic)) {
        roots.add("poll " + receivedTopic);
        assertions.add(trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("poll " + receivedTopic).hasNoParent()));
      }
    }
    for (String interceptor : asList("first", "second")) {
      for (String access : asList("peek", "iterator", "list", "list iterator", "after")) {
        String probe = interceptor + " " + access;
        roots.add(probe);
        assertions.add(
            trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName(probe).hasNoParent()));
      }
    }
    roots.add("framework after");
    assertions.add(trace ->
        trace.hasSpansSatisfyingExactly(span -> span.hasName("framework after").hasNoParent()));
    testing.waitAndAssertSortedTraces(
        orderByRootSpanName(roots.toArray(new String[0])), assertions);
  }

  private static Properties clientProperties() {
    Properties properties = new Properties();
    properties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
    return properties;
  }

  private static Properties consumerProperties() {
    Properties properties = clientProperties();
    properties.put(ConsumerConfig.GROUP_ID_CONFIG, UUID.randomUUID().toString());
    properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class);
    properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class);
    return properties;
  }

  private static Object workerSinkTask(KafkaConsumer<byte[], byte[]> consumer)
      throws ReflectiveOperationException {
    // WorkerSinkTask and its metrics group are package-private Connect implementation classes.
    Class<?> type = Class.forName("org.apache.kafka.connect.runtime.WorkerSinkTask");
    Object worker =
        mock(type, withSettings().mockMaker(MockMakers.SUBCLASS).defaultAnswer(CALLS_REAL_METHODS));
    Field consumerField = type.getDeclaredField("consumer");
    consumerField.setAccessible(true);
    consumerField.set(worker, consumer);
    Field metricsField = type.getDeclaredField("sinkTaskMetricsGroup");
    metricsField.setAccessible(true);
    metricsField.set(worker, mock(metricsField.getType()));
    return worker;
  }

  @SuppressWarnings("unchecked")
  private static ConsumerRecords<byte[], byte[]> pollConsumer(Object worker, Method method)
      throws ReflectiveOperationException {
    return (ConsumerRecords<byte[], byte[]>) method.invoke(worker, 100L);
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

  public static class ReplacingInterceptor implements ConsumerInterceptor<byte[], byte[]> {
    private Runnable callback;

    @Override
    public void configure(Map<String, ?> configs) {
      callback = (Runnable) configs.get("test.poll-callback");
    }

    @Override
    @SuppressWarnings("removal")
    public ConsumerRecords<byte[], byte[]> onConsume(ConsumerRecords<byte[], byte[]> records) {
      if (records.isEmpty()) {
        return records;
      }
      inspectOwnedRecords(records, "first");
      callback.run();
      TopicPartition partition = records.partitions().iterator().next();
      ConsumerRecord<byte[], byte[]> record = records.records(partition).get(0);
      ConsumerRecord<byte[], byte[]> copy =
          new ConsumerRecord<>(
              record.topic(), record.partition(), record.offset(), record.key(), record.value());
      record.headers().forEach(copy.headers()::add);
      return new ConsumerRecords<>(singletonMap(partition, singletonList(copy)));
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
