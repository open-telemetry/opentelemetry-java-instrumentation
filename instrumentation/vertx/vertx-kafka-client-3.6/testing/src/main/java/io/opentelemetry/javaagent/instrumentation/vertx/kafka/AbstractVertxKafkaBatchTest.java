/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.kafka;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;

import io.vertx.core.AsyncResult;
import io.vertx.core.Handler;
import io.vertx.kafka.client.common.TopicPartition;
import io.vertx.kafka.client.producer.KafkaProducerRecord;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

abstract class AbstractVertxKafkaBatchTest extends AbstractVertxKafkaTest {

  private static final Logger logger = LoggerFactory.getLogger(AbstractVertxKafkaBatchTest.class);

  private final CompletableFuture<Set<TopicPartition>> partitionsAssigned =
      new CompletableFuture<>();
  final BatchRecordsHandler batchRecordsHandler = new BatchRecordsHandler();

  final void subscribeToBatchTopic() {
    kafkaConsumer.partitionsAssignedHandler(partitions -> {
      if (!partitions.isEmpty()) {
        partitionsAssigned.complete(partitions);
      }
    });
    subscribe("testBatchTopic");
  }

  protected abstract void setFetchPaused(
      Set<TopicPartition> partitions, boolean paused, Handler<AsyncResult<Void>> handler);

  @SafeVarargs
  final void sendBatchMessages(KafkaProducerRecord<String, String>... records)
      throws InterruptedException, ExecutionException, TimeoutException {
    Set<TopicPartition> partitions = partitionsAssigned.get(30, SECONDS);
    // Retry if Kafka still delivers the messages in separate polls.
    int maxAttempts = 5;
    for (int i = 1; i <= maxAttempts; i++) {
      // Pause fetching, not just delivery: a scheduled poll must not see a partial batch.
      setFetchPausedAndWait(partitions, true);
      batchRecordsHandler.reset(records.length);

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

      setFetchPausedAndWait(partitions, false);
      kafkaConsumer.resume();
      batchRecordsHandler.waitForMessages();

      if (batchRecordsHandler.getLastBatchSize() == records.length) {
        break;
      } else if (i < maxAttempts) {
        batchRecordsHandler.waitForProcessedRecords();
        testing().clearData();
        logger.info("Messages weren't received as batch, retrying");
      }
    }
  }

  private void setFetchPausedAndWait(Set<TopicPartition> partitions, boolean paused)
      throws InterruptedException, ExecutionException, TimeoutException {
    CompletableFuture<Void> completion = new CompletableFuture<>();
    setFetchPaused(
        partitions,
        paused,
        result -> {
          if (result.succeeded()) {
            completion.complete(null);
          } else {
            completion.completeExceptionally(result.cause());
          }
        });
    completion.get(30, SECONDS);
  }
}
