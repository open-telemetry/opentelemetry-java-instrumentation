/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.kafka;

import static io.opentelemetry.api.common.AttributeKey.longKey;
import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.instrumentation.testing.util.TelemetryDataUtil.asRemote;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.satisfies;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_BATCH_MESSAGE_COUNT;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_CLIENT_ID;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_CONSUMER_GROUP_NAME;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_DESTINATION_NAME;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_DESTINATION_PARTITION_ID;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_OPERATION_NAME;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_OPERATION_TYPE;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MessagingSystemIncubatingValues.KAFKA;
import static java.util.Arrays.asList;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.AttributeAssertion;
import io.opentelemetry.sdk.trace.data.LinkData;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.vertx.core.AsyncResult;
import io.vertx.core.Context;
import io.vertx.core.Handler;
import io.vertx.core.Vertx;
import io.vertx.kafka.client.consumer.KafkaConsumer;
import io.vertx.kafka.client.producer.KafkaProducer;
import io.vertx.kafka.client.producer.KafkaProducerRecord;
import io.vertx.kafka.client.producer.RecordMetadata;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.assertj.core.api.AbstractLongAssert;
import org.assertj.core.api.AbstractStringAssert;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testcontainers.containers.output.Slf4jLogConsumer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public abstract class AbstractVertxKafkaTest {

  private static final Logger logger = LoggerFactory.getLogger(AbstractVertxKafkaTest.class);
  private static final boolean EXPERIMENTAL_ATTRIBUTES =
      Boolean.getBoolean("otel.instrumentation.kafka.experimental-span-attributes");

  @RegisterExtension final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  private KafkaContainer kafka;
  private Vertx vertx;
  private Context consumerContext;
  protected KafkaProducer<String, String> kafkaProducer;
  protected KafkaConsumer<String, String> kafkaConsumer;

  protected abstract InstrumentationExtension testing();

  protected abstract boolean hasConsumerGroup();

  protected abstract void closeKafkaConsumer(KafkaConsumer<?, ?> consumer);

  protected abstract void closeKafkaProducer(KafkaProducer<?, ?> producer);

  protected abstract void closeVertx(Vertx vertx);

  protected abstract void subscribe(String topic);

  protected void consumerBarrier(Handler<AsyncResult<?>> handler) {
    kafkaConsumer.assignment(handler::handle);
  }

  protected final void pauseConsumer() throws InterruptedException {
    CountDownLatch drained = new CountDownLatch(1);
    AtomicReference<Throwable> failure = new AtomicReference<>();
    consumerContext.runOnContext(unused -> {
      kafkaConsumer.pause();
      // A run already queued on this context can still submit one last poll. Queueing
      // assignment behind that run puts it on the consumer's worker after the poll, so its
      // callback runs after the poll's batch handler. It does not wait for records that the
      // paused stream still buffers.
      consumerContext.runOnContext(ignored ->
          consumerBarrier(result -> {
            failure.set(result.cause());
            drained.countDown();
          }));
    });
    assertThat(drained.await(30, SECONDS)).isTrue();
    assertThat(failure.get()).isNull();
  }

  @BeforeAll
  void setUpAll() throws InterruptedException, ExecutionException, TimeoutException {
    kafka =
        new KafkaContainer(DockerImageName.parse("apache/kafka:3.8.0"))
            .withEnv("KAFKA_HEAP_OPTS", "-Xmx256m")
            .withLogConsumer(new Slf4jLogConsumer(logger))
            .waitingFor(Wait.forLogMessage(".*started \\(kafka.server.Kafka.*Server\\).*", 1))
            .withStartupTimeout(Duration.ofMinutes(1));
    cleanup.deferAfterAll(kafka::stop);
    kafka.start();

    vertx = Vertx.vertx();
    cleanup.deferAfterAll(() -> closeVertx(vertx));
    kafkaProducer = KafkaProducer.create(vertx, producerProps());
    cleanup.deferAfterAll(() -> closeKafkaProducer(kafkaProducer));
    consumerContext = vertx.getOrCreateContext();
    kafkaConsumer =
        CompletableFuture.supplyAsync(
                () -> KafkaConsumer.<String, String>create(vertx, consumerProps()),
                task -> consumerContext.runOnContext(unused -> task.run()))
            .get(30, SECONDS);
    cleanup.deferAfterAll(() -> closeKafkaConsumer(kafkaConsumer));
  }

  private Properties producerProps() {
    Properties props = new Properties();
    props.put("bootstrap.servers", kafka.getBootstrapServers());
    props.put("retries", 0);
    props.put("key.serializer", StringSerializer.class);
    props.put("value.serializer", StringSerializer.class);
    return props;
  }

  private Properties consumerProps() {
    Properties props = new Properties();
    props.put("bootstrap.servers", kafka.getBootstrapServers());
    props.put("group.id", "test");
    props.put("enable.auto.commit", true);
    props.put("auto.commit.interval.ms", 10);
    props.put("session.timeout.ms", 30000);
    props.put("auto.offset.reset", "earliest");
    props.put("key.deserializer", StringDeserializer.class);
    props.put("value.deserializer", StringDeserializer.class);
    return props;
  }

  @SafeVarargs
  protected final void sendBatchMessages(KafkaProducerRecord<String, String>... records)
      throws InterruptedException {
    // This test assumes that messages are sent and received as a batch. Occasionally it happens
    // that the messages are not received as a batch, but one by one. This doesn't match what the
    // assertion expects. To reduce flakiness we retry the test when messages weren't received as
    // a batch.
    int maxAttempts = 5;
    for (int i = 1; i <= maxAttempts; i++) {
      pauseConsumer();
      testing().clearData();
      BatchRecordsHandler.reset(records.length);

      CountDownLatch sent = new CountDownLatch(records.length);
      testing()
          .runWithSpan(
              "producer",
              () -> {
                for (KafkaProducerRecord<String, String> record : records) {
                  sendRecord(record, result -> sent.countDown());
                }
              });
      assertThat(sent.await(30, SECONDS)).isTrue();

      kafkaConsumer.resume();
      BatchRecordsHandler.waitForMessages();

      if (BatchRecordsHandler.getLastBatchSize() == records.length) {
        break;
      } else if (i < maxAttempts) {
        // Let the record handlers finish before the next pause drains their synchronous exports.
        BatchRecordsHandler.waitForRecordsProcessed();
        logger.info("Messages weren't received as batch, retrying");
      }
    }
  }

  protected abstract void sendRecord(
      KafkaProducerRecord<String, String> record, Handler<AsyncResult<RecordMetadata>> handler);

  protected static List<AttributeAssertion> sendAttributes(
      KafkaProducerRecord<String, String> record) {
    List<AttributeAssertion> assertions =
        messagingAttributes(record.topic(), "send", "send", "producer");
    assertions.add(satisfies(MESSAGING_DESTINATION_PARTITION_ID, AbstractStringAssert::isNotEmpty));
    assertions.add(satisfies(longKey("kafka.offset"), AbstractLongAssert::isNotNegative));
    assertions.add(satisfies(stringKey("kafka.cluster.id"), AbstractStringAssert::isNotEmpty));
    assertions.add(
        satisfies(
            stringKey("kafka.bootstrap.servers"),
            EXPERIMENTAL_ATTRIBUTES
                ? val -> val.matches("^localhost:\\d+(,localhost:\\d+)*$")
                : val -> val.isNull()));
    String messageKey = record.key();
    if (messageKey != null) {
      assertions.add(equalTo(stringKey("kafka.message.key"), messageKey));
    }
    return assertions;
  }

  protected List<AttributeAssertion> receiveAttributes(String topic) {
    return batchConsumerAttributes(topic, "receive");
  }

  protected List<AttributeAssertion> batchProcessAttributes(String topic) {
    return batchConsumerAttributes(topic, "process");
  }

  private List<AttributeAssertion> batchConsumerAttributes(String topic, String operation) {
    List<AttributeAssertion> assertions =
        messagingAttributes(
            topic,
            operation.equals("receive") ? "poll" : operation,
            operation.equals("receive") ? "receive" : "process",
            "consumer");
    assertions.add(satisfies(MESSAGING_BATCH_MESSAGE_COUNT, AbstractLongAssert::isPositive));
    assertions.add(satisfies(stringKey("kafka.cluster.id"), AbstractStringAssert::isNotEmpty));
    assertions.add(equalTo(MESSAGING_CONSUMER_GROUP_NAME, hasConsumerGroup() ? "test" : null));
    assertions.add(satisfies(MESSAGING_DESTINATION_PARTITION_ID, AbstractStringAssert::isNotEmpty));
    return assertions;
  }

  // the offset and the message key stay on the links even when the batch carries a single record,
  // because they are only recommended on spans that describe a single message operation
  protected static LinkData batchRecordLink(SpanData producerSpan) {
    return LinkData.create(
        asRemote(producerSpan.getSpanContext()),
        Attributes.builder()
            .put(longKey("kafka.offset"), producerSpan.getAttributes().get(longKey("kafka.offset")))
            .put(
                stringKey("kafka.message.key"),
                producerSpan.getAttributes().get(stringKey("kafka.message.key")))
            .build());
  }

  protected List<AttributeAssertion> processAttributes(KafkaProducerRecord<String, String> record) {
    List<AttributeAssertion> assertions =
        messagingAttributes(record.topic(), "process", "process", "consumer");
    assertions.add(satisfies(MESSAGING_DESTINATION_PARTITION_ID, AbstractStringAssert::isNotEmpty));
    assertions.add(satisfies(longKey("kafka.offset"), AbstractLongAssert::isNotNegative));
    assertions.add(satisfies(stringKey("kafka.cluster.id"), AbstractStringAssert::isNotEmpty));
    assertions.add(
        satisfies(
            longKey("kafka.record.queue_time_ms"),
            EXPERIMENTAL_ATTRIBUTES ? val -> val.isNotNegative() : val -> val.isNull()));
    // consumer group is not available in version 0.11
    assertions.add(equalTo(MESSAGING_CONSUMER_GROUP_NAME, hasConsumerGroup() ? "test" : null));
    String messageKey = record.key();
    if (messageKey != null) {
      assertions.add(equalTo(stringKey("kafka.message.key"), messageKey));
    }

    return assertions;
  }

  private static List<AttributeAssertion> messagingAttributes(
      String topic, String operationName, String operationType, String clientIdPrefix) {
    List<AttributeAssertion> assertions =
        new ArrayList<>(
            asList(
                equalTo(stringKey("messaging.system.name"), KAFKA),
                equalTo(MESSAGING_DESTINATION_NAME, topic),
                equalTo(MESSAGING_OPERATION_NAME, operationName),
                equalTo(MESSAGING_OPERATION_TYPE, operationType)));

    assertions.add(satisfies(MESSAGING_CLIENT_ID, val -> val.startsWith(clientIdPrefix)));
    return assertions;
  }

  protected static List<AttributeAssertion> withErrorType(List<AttributeAssertion> assertions) {
    List<AttributeAssertion> result = new ArrayList<>(assertions);
    result.add(equalTo(ERROR_TYPE, IllegalArgumentException.class.getName()));
    return result;
  }
}
