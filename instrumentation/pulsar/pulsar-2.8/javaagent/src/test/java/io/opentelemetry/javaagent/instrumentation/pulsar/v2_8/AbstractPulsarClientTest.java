/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.pulsar.v2_8;

import static io.opentelemetry.api.common.AttributeKey.stringArrayKey;
import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.api.trace.SpanKind.CLIENT;
import static io.opentelemetry.instrumentation.testing.util.TelemetryDataUtil.asRemote;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.satisfies;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_BATCH_MESSAGE_COUNT;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_DESTINATION_NAME;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_DESTINATION_PARTITION_ID;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_DESTINATION_SUBSCRIPTION_NAME;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_MESSAGE_BODY_SIZE;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_MESSAGE_ID;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_OPERATION_NAME;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_OPERATION_TYPE;
import static java.util.Arrays.asList;
import static java.util.Collections.singletonList;
import static java.util.concurrent.TimeUnit.MINUTES;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.AttributeAssertion;
import io.opentelemetry.sdk.trace.data.LinkData;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.lang.reflect.Field;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.pulsar.PulsarVersion;
import org.apache.pulsar.client.admin.PulsarAdmin;
import org.apache.pulsar.client.api.BatchReceivePolicy;
import org.apache.pulsar.client.api.Consumer;
import org.apache.pulsar.client.api.Message;
import org.apache.pulsar.client.api.MessageId;
import org.apache.pulsar.client.api.Messages;
import org.apache.pulsar.client.api.Producer;
import org.apache.pulsar.client.api.PulsarClient;
import org.apache.pulsar.client.api.PulsarClientException;
import org.apache.pulsar.client.api.Schema;
import org.apache.pulsar.client.api.SubscriptionInitialPosition;
import org.apache.pulsar.client.impl.ConsumerBase;
import org.apache.pulsar.common.naming.TopicName;
import org.assertj.core.api.AbstractLongAssert;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testcontainers.containers.output.Slf4jLogConsumer;
import org.testcontainers.pulsar.PulsarContainer;
import org.testcontainers.utility.DockerImageName;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
abstract class AbstractPulsarClientTest {
  private static final boolean EXPERIMENTAL_ATTRIBUTES_ENABLED =
      Boolean.getBoolean("otel.instrumentation.pulsar.experimental-span-attributes");

  static <T> T experimental(T value) {
    return EXPERIMENTAL_ATTRIBUTES_ENABLED ? value : null;
  }

  private static final Logger logger = LoggerFactory.getLogger(AbstractPulsarClientTest.class);

  static final String INSTRUMENTATION_NAME = "io.opentelemetry.pulsar-2.8";

  // Pulsar 2.8 transaction clients lack the coordinator-connect handshake required by newer
  // brokers. The v5 API requires a 5.x broker.
  private static final DockerImageName DEFAULT_IMAGE_NAME =
      DockerImageName.parse(
          Integer.parseInt(PulsarVersion.getVersion().split("\\.")[0]) >= 5
              ? "apachepulsar/pulsar:5.0.0"
              : "apachepulsar/pulsar:2.8.0");

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  static final double[] DURATION_BUCKETS =
      new double[] {
        0.005, 0.01, 0.025, 0.05, 0.075, 0.1, 0.25, 0.5, 0.75, 1.0, 2.5, 5.0, 7.5, 10.0
      };

  @RegisterExtension final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  PulsarClient client;
  PulsarAdmin admin;

  String brokerHost;
  int brokerPort;

  @BeforeAll
  void beforeAll() throws PulsarClientException {
    PulsarContainer pulsar =
        new PulsarContainer(DEFAULT_IMAGE_NAME)
            .withEnv("PULSAR_MEM", "-Xmx128m")
            .withLogConsumer(new Slf4jLogConsumer(logger))
            .withStartupTimeout(Duration.ofMinutes(2))
            .withTransactions();
    cleanup.deferAfterAll(pulsar);
    pulsar.start();

    brokerHost = pulsar.getHost();
    brokerPort = pulsar.getMappedPort(6650);
    client =
        PulsarClient.builder()
            .serviceUrl(pulsar.getPulsarBrokerUrl())
            .enableTransaction(true)
            .build();
    cleanup.deferAfterAll(client);
    admin = PulsarAdmin.builder().serviceHttpUrl(pulsar.getHttpServiceUrl()).build();
    cleanup.deferAfterAll(admin);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void cancellingPendingReceiveRemovesSdkQueueEntry(boolean batch) throws Exception {
    String topic = "persistent://public/default/cancel-pending-" + batch;
    admin.topics().createNonPartitionedTopic(topic);
    Consumer<String> consumer =
        client
            .newConsumer(Schema.STRING)
            .subscriptionName("cancel-sub")
            .topic(topic)
            .batchReceivePolicy(
                BatchReceivePolicy.builder().maxNumMessages(1).timeout(1, MINUTES).build())
            .subscribe();
    cleanup.deferCleanup(consumer);

    CompletableFuture<?> result =
        testing.runWithSpan(
            "receive-parent", () -> batch ? consumer.batchReceiveAsync() : consumer.receiveAsync());
    // Inspect the SDK queue, not instrumentation state, to establish that the receive is pending.
    Field queueField =
        ConsumerBase.class.getDeclaredField(batch ? "pendingBatchReceives" : "pendingReceives");
    queueField.setAccessible(true);
    AtomicReference<Queue<?>> pending = new AtomicReference<>();
    await()
        .untilAsserted(() -> {
          Queue<?> queue = (Queue<?>) queueField.get(consumer);
          assertThat(queue).hasSize(1);
          pending.set(queue);
        });
    Object sdkEntry = pending.get().peek();
    CompletableFuture<?> callback =
        result.whenComplete((value, error) -> {
          assertThat(error).isInstanceOf(CancellationException.class);
          testing.runWithSpan("cancel-callback", () -> {});
        });

    testing.runWithSpan("cancel-parent", () -> assertThat(result.cancel(false)).isTrue());

    assertThat(result.isCancelled()).isTrue();
    assertThat(callback.isCompletedExceptionally()).isTrue();
    await().untilAsserted(() -> assertThat(pending.get()).isEmpty());
    if (batch) {
      assertThat(sdkEntry)
          .extracting("future")
          .matches(future -> ((CompletableFuture<?>) future).isCancelled());
    } else {
      assertThat(((CompletableFuture<?>) sdkEntry).isCancelled()).isTrue();
    }
    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(span -> span.hasName("receive-parent").hasNoParent()),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("cancel-parent").hasNoParent(),
                span -> span.hasName("cancel-callback").hasParent(trace.getSpan(0))));
  }

  @Test
  void testConsumeNonPartitionedTopicUsingBatchReceive() throws Exception {
    String topic = "persistent://public/default/testConsumeNonPartitionedTopicCallBatchReceive";
    admin.topics().createNonPartitionedTopic(topic);
    Consumer<String> consumer =
        client
            .newConsumer(Schema.STRING)
            .subscriptionName("test_sub")
            .topic(topic)
            .subscriptionInitialPosition(SubscriptionInitialPosition.Earliest)
            .subscribe();
    cleanup.deferCleanup(consumer);

    Producer<String> producer =
        client.newProducer(Schema.STRING).topic(topic).enableBatching(false).create();
    cleanup.deferCleanup(producer);

    String msg = "test";
    MessageId msgId = testing.runWithSpan("parent", () -> producer.send(msg));

    testing.runWithSpan(
        "receive-parent",
        () -> {
          Messages<String> receivedMsg = consumer.batchReceive();
          consumer.acknowledge(receivedMsg);
        });
    AtomicReference<SpanData> producerSpan = new AtomicReference<>();

    testing.waitAndAssertTraces(
        trace -> {
          trace.hasSpansSatisfyingExactly(
              span -> span.hasName("parent").hasKind(SpanKind.INTERNAL).hasNoParent(),
              span ->
                  span.hasName("send " + topic)
                      .hasKind(SpanKind.PRODUCER)
                      .hasParent(trace.getSpan(0))
                      .hasAttributesSatisfyingExactly(
                          sendAttributes(topic, msgId.toString(), false)));
          producerSpan.set(trace.getSpan(1));
        },
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("receive-parent").hasKind(SpanKind.INTERNAL).hasNoParent(),
                span ->
                    span.hasName("receive " + topic)
                        .hasKind(CLIENT)
                        .hasLinks(batchLink(producerSpan.get(), msgId.toString()))
                        .hasParent(trace.getSpan(0))
                        .hasAttributesSatisfyingExactly(
                            batchReceiveAttributes(topic, null, false))));
  }

  @Test
  void testConsumeNonPartitionedTopicUsingBatchReceiveAsync() throws Exception {
    String topic =
        "persistent://public/default/testConsumeNonPartitionedTopicCallBatchReceiveAsync";
    admin.topics().createNonPartitionedTopic(topic);
    Consumer<String> consumer =
        client
            .newConsumer(Schema.STRING)
            .subscriptionName("test_sub")
            .topic(topic)
            .subscriptionInitialPosition(SubscriptionInitialPosition.Earliest)
            .subscribe();
    cleanup.deferCleanup(consumer);

    Producer<String> producer =
        client.newProducer(Schema.STRING).topic(topic).enableBatching(false).create();
    cleanup.deferCleanup(producer);

    String msg = "test";
    MessageId msgId = testing.runWithSpan("parent", () -> producer.send(msg));

    CompletableFuture<Messages<String>> result =
        testing.runWithSpan(
            "receive-parent",
            () ->
                consumer
                    .batchReceiveAsync()
                    .whenComplete((messages, throwable) -> {
                      if (messages != null) {
                        testing.runWithSpan(
                            "callback", () -> acknowledgeMessages(consumer, messages));
                      }
                    }));

    assertThat(result.get(1, MINUTES)).hasSize(1);

    AtomicReference<SpanData> producerSpan = new AtomicReference<>();
    testing.waitAndAssertTraces(
        trace -> {
          trace.hasSpansSatisfyingExactly(
              span -> span.hasName("parent").hasKind(SpanKind.INTERNAL).hasNoParent(),
              span ->
                  span.hasName("send " + topic)
                      .hasKind(SpanKind.PRODUCER)
                      .hasParent(trace.getSpan(0))
                      .hasAttributesSatisfyingExactly(
                          sendAttributes(topic, msgId.toString(), false)));

          producerSpan.set(trace.getSpan(1));
        },
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("receive-parent").hasKind(SpanKind.INTERNAL).hasNoParent(),
                span ->
                    span.hasName("receive " + topic)
                        .hasKind(CLIENT)
                        .hasParent(trace.getSpan(0))
                        .hasLinks(batchLink(producerSpan.get(), msgId.toString()))
                        .hasAttributesSatisfyingExactly(batchReceiveAttributes(topic, null, false)),
                span ->
                    span.hasName("callback")
                        .hasKind(SpanKind.INTERNAL)
                        .hasParent(trace.getSpan(0))));
  }

  @Test
  void failedReceivePreservesParent() throws Exception {
    String topic = "persistent://public/default/failedReceivePreservesParent";
    admin.topics().createNonPartitionedTopic(topic);
    Consumer<String> consumer =
        client.newConsumer(Schema.STRING).subscriptionName("test_sub").topic(topic).subscribe();
    cleanup.deferCleanup(consumer);

    CompletableFuture<Message<String>> receive =
        testing.runWithSpan("receive-parent", consumer::receiveAsync);
    consumer.close();

    assertThatThrownBy(() -> receive.get(1, MINUTES))
        .hasCauseInstanceOf(PulsarClientException.class);
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("receive-parent").hasKind(SpanKind.INTERNAL).hasNoParent()));
  }

  @Test
  void failedBatchReceivePreservesParent() throws Exception {
    String topic = "persistent://public/default/failedBatchReceivePreservesParent";
    admin.topics().createNonPartitionedTopic(topic);
    Consumer<String> consumer =
        client.newConsumer(Schema.STRING).subscriptionName("test_sub").topic(topic).subscribe();
    cleanup.deferCleanup(consumer);

    consumer.close();
    CompletableFuture<Messages<String>> receive =
        testing.runWithSpan("receive-parent", consumer::batchReceiveAsync);

    assertThatThrownBy(() -> receive.get(1, MINUTES))
        .hasCauseInstanceOf(PulsarClientException.class);
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("receive-parent").hasKind(SpanKind.INTERNAL).hasNoParent()));
  }

  List<AttributeAssertion> sendAttributes(
      String destination, String messageId, boolean testHeaders) {
    List<AttributeAssertion> assertions =
        new ArrayList<>(
            asList(
                equalTo(stringKey("messaging.system.name"), "pulsar"),
                equalTo(SERVER_ADDRESS, brokerHost),
                equalTo(SERVER_PORT, brokerPort),
                equalTo(MESSAGING_DESTINATION_NAME, destinationName(destination)),
                equalTo(MESSAGING_OPERATION_NAME, "send"),
                equalTo(MESSAGING_OPERATION_TYPE, "send"),
                equalTo(MESSAGING_MESSAGE_ID, messageId),
                // messaging.message.body.size requires opt-in
                equalTo(MESSAGING_MESSAGE_BODY_SIZE, null),
                equalTo(stringKey("pulsar.message.type"), experimental("normal"))));
    if (testHeaders) {
      assertions.add(
          equalTo(stringArrayKey("messaging.header.Test-Message-Header"), singletonList("test")));
    }
    assertions.add(
        equalTo(MESSAGING_DESTINATION_PARTITION_ID, destinationPartitionId(destination)));
    return assertions;
  }

  List<AttributeAssertion> batchReceiveAttributes(
      String destination, String messageId, boolean testHeaders) {
    return receiveAttributes(destination, messageId, testHeaders, true);
  }

  private static LinkData batchLink(SpanData producerSpan, String messageId) {
    return LinkData.create(
        asRemote(producerSpan.getSpanContext()), Attributes.of(MESSAGING_MESSAGE_ID, messageId));
  }

  List<AttributeAssertion> receiveAttributes(
      String destination, String messageId, boolean testHeaders) {
    return receiveAttributes(destination, messageId, testHeaders, false);
  }

  List<AttributeAssertion> receiveAttributes(
      String destination, String messageId, boolean testHeaders, boolean isBatch) {
    List<AttributeAssertion> assertions =
        new ArrayList<>(
            asList(
                equalTo(stringKey("messaging.system.name"), "pulsar"),
                equalTo(SERVER_ADDRESS, brokerHost),
                equalTo(SERVER_PORT, brokerPort),
                equalTo(MESSAGING_DESTINATION_NAME, destinationName(destination)),
                equalTo(MESSAGING_OPERATION_NAME, "receive"),
                equalTo(MESSAGING_OPERATION_TYPE, "receive"),
                equalTo(MESSAGING_MESSAGE_ID, messageId),
                equalTo(MESSAGING_DESTINATION_SUBSCRIPTION_NAME, "test_sub"),
                equalTo(MESSAGING_MESSAGE_BODY_SIZE, null)));
    if (testHeaders) {
      assertions.add(
          equalTo(stringArrayKey("messaging.header.Test-Message-Header"), singletonList("test")));
    }
    if (isBatch) {
      assertions.add(satisfies(MESSAGING_BATCH_MESSAGE_COUNT, AbstractLongAssert::isPositive));
    }
    assertions.add(
        equalTo(MESSAGING_DESTINATION_PARTITION_ID, destinationPartitionId(destination)));
    return assertions;
  }

  static List<AttributeAssertion> processAttributes(
      String destination, String messageId, boolean testHeaders) {
    List<AttributeAssertion> assertions =
        new ArrayList<>(
            asList(
                equalTo(stringKey("messaging.system.name"), "pulsar"),
                equalTo(MESSAGING_DESTINATION_NAME, destinationName(destination)),
                equalTo(MESSAGING_OPERATION_NAME, "process"),
                equalTo(MESSAGING_OPERATION_TYPE, "process"),
                equalTo(MESSAGING_MESSAGE_ID, messageId),
                equalTo(MESSAGING_DESTINATION_SUBSCRIPTION_NAME, "test_sub"),
                equalTo(MESSAGING_MESSAGE_BODY_SIZE, null)));
    if (testHeaders) {
      assertions.add(
          equalTo(stringArrayKey("messaging.header.Test-Message-Header"), singletonList("test")));
    }
    assertions.add(
        equalTo(MESSAGING_DESTINATION_PARTITION_ID, destinationPartitionId(destination)));
    return assertions;
  }

  // the destination name is fully qualified and excludes the "-partition-N" suffix;
  // the partition is recorded in messaging.destination.partition.id
  static String destinationName(String topic) {

    int suffixIndex = partitionSuffixIndex(topic);
    String destination = suffixIndex == -1 ? topic : topic.substring(0, suffixIndex);
    return TopicName.get(destination).toString();
  }

  private static String destinationPartitionId(String topic) {
    int suffixIndex = partitionSuffixIndex(topic);
    return suffixIndex == -1
        ? null
        : topic.substring(suffixIndex + TopicName.PARTITIONED_TOPIC_SUFFIX.length());
  }

  private static int partitionSuffixIndex(String topic) {
    int partitionIndex = TopicName.getPartitionIndex(topic);
    if (partitionIndex == -1) {
      return -1;
    }
    int suffixIndex = topic.lastIndexOf(TopicName.PARTITIONED_TOPIC_SUFFIX);
    if (suffixIndex == -1
        || !topic
            .substring(suffixIndex + TopicName.PARTITIONED_TOPIC_SUFFIX.length())
            .equals(String.valueOf(partitionIndex))) {
      return -1;
    }
    return suffixIndex;
  }

  static void acknowledgeMessage(Consumer<String> consumer, Message<String> message) {
    try {
      consumer.acknowledge(message);
    } catch (PulsarClientException e) {
      throw new RuntimeException(e);
    }
  }

  static void acknowledgeMessages(Consumer<String> consumer, Messages<String> messages) {
    try {
      consumer.acknowledge(messages);
    } catch (PulsarClientException e) {
      throw new RuntimeException(e);
    }
  }
}
