/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.kafkaclient.v3_6;

import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;

import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.javaagent.instrumentation.vertx.kafka.AbstractBatchRecordsNoReceiveTelemetryVertxKafkaTest;
import io.vertx.core.AsyncResult;
import io.vertx.core.Handler;
import io.vertx.core.Vertx;
import io.vertx.kafka.client.common.TopicPartition;
import io.vertx.kafka.client.consumer.KafkaConsumer;
import io.vertx.kafka.client.producer.KafkaProducer;
import io.vertx.kafka.client.producer.KafkaProducerRecord;
import io.vertx.kafka.client.producer.RecordMetadata;
import java.util.Set;
import org.junit.jupiter.api.extension.RegisterExtension;

class BatchRecordsNoReceiveTelemetryVertxKafka36Test
    extends AbstractBatchRecordsNoReceiveTelemetryVertxKafkaTest {
  @RegisterExtension
  private static final InstrumentationExtension testing =
      AgentInstrumentationExtension.builder()
          .allowAdditionalSpanScopes("io.opentelemetry.kafka-clients-0.11")
          .build();

  @Override
  protected InstrumentationExtension testing() {
    return testing;
  }

  @Override
  protected boolean hasConsumerGroup() {
    // consumer group is not available in version 0.11
    return testLatestDeps();
  }

  @Override
  protected void closeKafkaConsumer(KafkaConsumer<?, ?> consumer) {
    consumer.close();
  }

  @Override
  protected void closeKafkaProducer(KafkaProducer<?, ?> producer) {
    producer.close();
  }

  @Override
  protected void closeVertx(Vertx vertx) {
    vertx.close();
  }

  @SuppressWarnings({"unchecked", "rawtypes"})
  @Override
  protected void sendRecord(
      KafkaProducerRecord<String, String> record, Handler<AsyncResult<RecordMetadata>> handler) {
    // using raw type to avoid compilation failure in latest dep tests because the expected generic
    // type has changed
    kafkaProducer.write(record, (Handler) handler);
  }

  @Override
  protected void subscribe(String topic) {
    kafkaConsumer.subscribe(topic);
  }

  @Override
  protected void setFetchPaused(
      Set<TopicPartition> partitions, boolean paused, Handler<AsyncResult<Void>> handler) {
    if (paused) {
      kafkaConsumer.pause(partitions, handler);
    } else {
      kafkaConsumer.resume(partitions, handler);
    }
  }
}
