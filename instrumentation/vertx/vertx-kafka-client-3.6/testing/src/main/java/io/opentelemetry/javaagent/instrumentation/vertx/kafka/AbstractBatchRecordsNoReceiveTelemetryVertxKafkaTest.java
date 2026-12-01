/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.kafka;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.instrumentation.testing.junit.messaging.KafkaMessagingMetricsAssertions.assertProcessDurationMetrics;
import static io.opentelemetry.instrumentation.testing.junit.messaging.KafkaMessagingMetricsAssertions.assertProcessMetricPointCounts;
import static io.opentelemetry.instrumentation.testing.junit.messaging.KafkaMessagingMetricsAssertions.assertTotalConsumedMessages;
import static io.opentelemetry.instrumentation.testing.util.TelemetryDataUtil.asRemote;
import static io.opentelemetry.instrumentation.testing.util.TelemetryDataUtil.orderByRootSpanKind;
import static io.opentelemetry.javaagent.bootstrap.kafka.KafkaClientsConsumerProcessTracing.processSpanEnabledSupplier;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.sdk.trace.data.LinkData;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.data.StatusData;
import io.vertx.kafka.client.producer.KafkaProducerRecord;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

// ordering is needed to ensure that the error case runs last - throwing errors in the batch handler
// is possible and tolerated, but it messes up the internal state of the vertx kafka consumer
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public abstract class AbstractBatchRecordsNoReceiveTelemetryVertxKafkaTest
    extends AbstractVertxKafkaTest {

  private final CountDownLatch consumerReady = new CountDownLatch(1);

  @BeforeAll
  void setUpTopicAndConsumer() {
    // in Vertx, a batch handler is something that runs in addition to the regular single record
    // handler -- the KafkaConsumer won't start polling unless you set the regular handler
    kafkaConsumer.batchHandler(BatchRecordsHandler.INSTANCE);
    kafkaConsumer.handler(record -> {
      assertThat(processSpanEnabledSupplier().getAsBoolean()).isTrue();
      testing().runWithSpan("process " + record.value(), () -> {});
    });

    kafkaConsumer.partitionsAssignedHandler(partitions -> consumerReady.countDown());
    subscribe("testBatchTopic");
  }

  @Order(1)
  @Test
  void shouldCreateSpansForBatchReceiveAndProcess() throws InterruptedException {
    assertThat(consumerReady.await(30, SECONDS)).isTrue();

    KafkaProducerRecord<String, String> record1 =
        KafkaProducerRecord.create("testBatchTopic", "10", "testSpan1");
    KafkaProducerRecord<String, String> record2 =
        KafkaProducerRecord.create("testBatchTopic", "20", "testSpan2");
    sendBatchMessages(record1, record2);

    AtomicReference<SpanData> producer1 = new AtomicReference<>();
    AtomicReference<SpanData> producer2 = new AtomicReference<>();

    testing()
        .waitAndAssertSortedTraces(
            orderByRootSpanKind(SpanKind.INTERNAL, SpanKind.CONSUMER),
            trace -> {
              SpanData send1 =
                  trace.actual().stream()
                      .filter(spanData ->
                          spanData.getKind() == SpanKind.PRODUCER
                              && record1.key().equals(
                                  spanData.getAttributes().get(stringKey("kafka.message.key"))))
                      .findFirst()
                      .orElseThrow(AssertionError::new);
              SpanData send2 =
                  trace.actual().stream()
                      .filter(spanData ->
                          spanData.getKind() == SpanKind.PRODUCER
                              && record2.key().equals(
                                  spanData.getAttributes().get(stringKey("kafka.message.key"))))
                      .findFirst()
                      .orElseThrow(AssertionError::new);
              SpanData process1 =
                  trace.actual().stream()
                      .filter(spanData ->
                          spanData.getKind() == SpanKind.CONSUMER
                              && spanData.getParentSpanId().equals(send1.getSpanId()))
                      .findFirst()
                      .orElseThrow(AssertionError::new);
              SpanData process2 =
                  trace.actual().stream()
                      .filter(spanData ->
                          spanData.getKind() == SpanKind.CONSUMER
                              && spanData.getParentSpanId().equals(send2.getSpanId()))
                      .findFirst()
                      .orElseThrow(AssertionError::new);

              trace.hasSpansSatisfyingExactlyInAnyOrder(
                  span -> span.hasName("producer"),

                  // first record
                  span ->
                      span.hasName("send testBatchTopic")
                          .hasKind(SpanKind.PRODUCER)
                          .hasParent(trace.getSpan(0))
                          .hasAttributesSatisfyingExactly(sendAttributes(record1)),
                  span -> {
                    span.hasName("process testBatchTopic")
                        .hasKind(SpanKind.CONSUMER)
                        .hasParent(send1)
                        .hasAttributesSatisfyingExactly(processAttributes(record1));
                    span.hasLinks(LinkData.create(asRemote(send1.getSpanContext())));
                  },
                  span -> span.hasName("process testSpan1").hasParent(process1),

                  // second record
                  span ->
                      span.hasName("send testBatchTopic")
                          .hasKind(SpanKind.PRODUCER)
                          .hasParent(trace.getSpan(0))
                          .hasAttributesSatisfyingExactly(sendAttributes(record2)),
                  span -> {
                    span.hasName("process testBatchTopic")
                        .hasKind(SpanKind.CONSUMER)
                        .hasParent(send2)
                        .hasAttributesSatisfyingExactly(processAttributes(record2));
                    span.hasLinks(LinkData.create(asRemote(send2.getSpanContext())));
                  },
                  span -> span.hasName("process testSpan2").hasParent(process2));

              producer1.set(send1);
              producer2.set(send2);
            },
            trace ->
                trace.hasSpansSatisfyingExactly(
                    // batch consumer
                    span ->
                        span.hasName("process testBatchTopic")
                            .hasKind(SpanKind.CONSUMER)
                            .hasNoParent()
                            .hasLinks(
                                batchRecordLink(producer1.get()), batchRecordLink(producer2.get()))
                            .hasAttributesSatisfyingExactly(
                                batchProcessAttributes("testBatchTopic")),
                    span -> span.hasName("batch consumer").hasParent(trace.getSpan(0))));
    assertProcessDurationMetrics(
        testing(),
        "io.opentelemetry.vertx-kafka-client-3.6",
        "testBatchTopic",
        hasConsumerGroup() ? "test" : null,
        "0",
        3,
        null);
    // all of the records come from the same partition, so the batch process operation and the
    // per-record process operations share a single duration point
    assertProcessMetricPointCounts(testing(), "io.opentelemetry.vertx-kafka-client-3.6", 1);
    // the per-record process operations must not also count the two deliveries the batch process
    // operation already counted
    assertTotalConsumedMessages(testing(), "io.opentelemetry.vertx-kafka-client-3.6", 2);
  }

  @Order(2)
  @Test
  void shouldHandleFailureInKafkaBatchListener() throws InterruptedException {
    assertThat(consumerReady.await(30, SECONDS)).isTrue();

    KafkaProducerRecord<String, String> record =
        KafkaProducerRecord.create("testBatchTopic", "10", "error");
    sendBatchMessages(record);
    // make sure that the consumer eats up any leftover records
    kafkaConsumer.resume();

    AtomicReference<SpanData> producer = new AtomicReference<>();

    // the regular handler is not being called if the batch one fails
    testing()
        .waitAndAssertSortedTraces(
            orderByRootSpanKind(SpanKind.INTERNAL, SpanKind.CONSUMER),
            trace -> {
              trace.hasSpansSatisfyingExactly(
                  span -> span.hasName("producer"),
                  span ->
                      span.hasName("send testBatchTopic")
                          .hasKind(SpanKind.PRODUCER)
                          .hasParent(trace.getSpan(0))
                          .hasAttributesSatisfyingExactly(sendAttributes(record)),
                  span -> {
                    span.hasName("process testBatchTopic")
                        .hasKind(SpanKind.CONSUMER)
                        .hasParent(trace.getSpan(1))
                        .hasAttributesSatisfyingExactly(processAttributes(record));
                    span.hasLinks(LinkData.create(asRemote(trace.getSpan(1).getSpanContext())));
                  },
                  span -> span.hasName("process error").hasParent(trace.getSpan(2)));

              producer.set(trace.getSpan(1));
            },
            trace ->
                trace.hasSpansSatisfyingExactly(
                    span ->
                        span.hasName("process testBatchTopic")
                            .hasKind(SpanKind.CONSUMER)
                            .hasNoParent()
                            .hasLinks(batchRecordLink(producer.get()))
                            .hasStatus(StatusData.error())
                            .hasException(new IllegalArgumentException("boom"))
                            .hasAttributesSatisfyingExactly(
                                withErrorType(batchProcessAttributes("testBatchTopic"))),
                    span -> span.hasName("batch consumer").hasParent(trace.getSpan(0))));
    assertProcessDurationMetrics(
        testing(),
        "io.opentelemetry.vertx-kafka-client-3.6",
        "testBatchTopic",
        hasConsumerGroup() ? "test" : null,
        "0",
        1,
        null);
    assertProcessMetricPointCounts(testing(), "io.opentelemetry.vertx-kafka-client-3.6", 2);
    assertTotalConsumedMessages(testing(), "io.opentelemetry.vertx-kafka-client-3.6", 1);
  }
}
