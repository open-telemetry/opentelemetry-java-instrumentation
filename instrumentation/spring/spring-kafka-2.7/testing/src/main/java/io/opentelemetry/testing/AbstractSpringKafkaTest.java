/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.testing;

import static io.opentelemetry.api.common.AttributeKey.longKey;
import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.instrumentation.testing.util.TelemetryDataUtil.asRemote;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.trace.data.LinkData;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

public abstract class AbstractSpringKafkaTest {

  private static final Logger logger = LoggerFactory.getLogger(AbstractSpringKafkaTest.class);

  @RegisterExtension static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  protected static KafkaContainer kafka;

  protected KafkaTemplate<String, String> kafkaTemplate;

  private MessageListenerContainer batchListenerContainer;

  @BeforeAll
  static void setUpKafka() {
    kafka =
        new KafkaContainer(DockerImageName.parse("apache/kafka:3.8.0"))
            .withEnv("KAFKA_HEAP_OPTS", "-Xmx256m")
            .waitingFor(Wait.forLogMessage(".*started \\(kafka.server.Kafka.*Server\\).*", 1))
            .withStartupTimeout(Duration.ofMinutes(1));
    cleanup.deferAfterAll(kafka::stop);
    kafka.start();
  }

  protected abstract InstrumentationExtension testing();

  protected abstract List<Class<?>> additionalSpringConfigs();

  @SuppressWarnings("unchecked")
  @BeforeEach
  void setUpApp() {
    SingleRecordListener.runOnNextNestedRecord(null);
    BatchRecordListener.runOnNextNestedRecord(null);
    Map<String, Object> props = new HashMap<>();
    props.put("spring.jmx.enabled", false);
    props.put("spring.main.web-application-type", "none");
    props.put("spring.kafka.bootstrap-servers", kafka.getBootstrapServers());
    props.put("spring.kafka.consumer.auto-offset-reset", "earliest");
    props.put("spring.kafka.consumer.linger-ms", 10);
    // wait 1s between poll() calls
    props.put("spring.kafka.listener.idle-between-polls", 1000);
    props.put("spring.kafka.producer.transaction-id-prefix", "test-");

    SpringApplication app = new SpringApplication(ConsumerConfig.class);
    app.addPrimarySources(additionalSpringConfigs());
    app.setDefaultProperties(props);
    ConfigurableApplicationContext applicationContext = app.run();
    cleanup.deferCleanup(applicationContext);
    kafkaTemplate = applicationContext.getBean("kafkaTemplate", KafkaTemplate.class);
    batchListenerContainer =
        applicationContext
            .getBean(KafkaListenerEndpointRegistry.class)
            .getListenerContainer("testBatchListener");
  }

  private static final MethodHandle send;

  static {
    MethodHandle sendMethod = null;
    Exception failure = null;
    try {
      Class<?> listenableFutureClass =
          Class.forName("org.springframework.util.concurrent.ListenableFuture");
      sendMethod =
          MethodHandles.lookup()
              .findVirtual(
                  KafkaOperations.class,
                  "send",
                  MethodType.methodType(
                      listenableFutureClass, String.class, Object.class, Object.class));
    } catch (ClassNotFoundException | NoSuchMethodException ignored) {
      // spring-kafka 3.0 changed the return type
      try {
        sendMethod =
            MethodHandles.lookup()
                .findVirtual(
                    KafkaOperations.class,
                    "send",
                    MethodType.methodType(
                        CompletableFuture.class, String.class, Object.class, Object.class));
      } catch (ReflectiveOperationException e) {
        failure = e;
      }
    } catch (IllegalAccessException e) {
      failure = e;
    }
    if (sendMethod == null) {
      throw new AssertionError("Could not find the KafkaOperations#send() method", failure);
    }
    send = sendMethod;
  }

  protected void send(String topic, String key, String data) {
    try {
      send.invoke(kafkaTemplate, topic, key, data);
    } catch (Throwable t) {
      throw new AssertionError(t);
    }
  }

  protected void runOnNextNestedRecord(Runnable callback) {
    SingleRecordListener.runOnNextNestedRecord(callback);
  }

  protected void runOnNextNestedBatch(Runnable callback) {
    BatchRecordListener.runOnNextNestedRecord(callback);
  }

  protected void sendBatchMessages(Map<String, String> keyToData) throws InterruptedException {
    // This test assumes that messages are sent and received as a batch. Occasionally it happens
    // that the messages are not received as a batch, but one by one. This doesn't match what the
    // assertion expects. To reduce flakiness we retry the test when messages weren't received as
    // a batch.
    int maxAttempts = 5;
    for (int i = 1; i <= maxAttempts; i++) {
      BatchRecordListener.reset(keyToData.size());

      testing()
          .runWithSpan(
              "producer",
              () -> {
                kafkaTemplate.executeInTransaction(ops -> {
                  keyToData.forEach((key, data) -> send("testBatchTopic", key, data));
                  return 0;
                });
              });

      BatchRecordListener.waitForMessages();
      if (BatchRecordListener.getLastBatchSize() == keyToData.size()) {
        break;
      } else if (i < maxAttempts) {
        // Stop the listener so every poll and listener invocation finishes before the reset.
        CountDownLatch stopped = new CountDownLatch(1);
        batchListenerContainer.stop(stopped::countDown);
        assertThat(stopped.await(30, SECONDS)).isTrue();
        testing().clearData();
        batchListenerContainer.start();
        logger.info("Messages weren't received as batch, retrying");
      }
    }
    assertThat(BatchRecordListener.getLastBatchSize()).isEqualTo(keyToData.size());
  }

  protected static Consumer<List<? extends LinkData>> links(SpanData... producerSpans) {
    return links -> {
      assertThat(links).hasSize(producerSpans.length);
      for (SpanData producerSpan : producerSpans) {
        assertThat(links)
            .anySatisfy(link -> {
              assertThat(link.getSpanContext().getTraceId())
                  .isEqualTo(producerSpan.getSpanContext().getTraceId());
              assertThat(link.getSpanContext().getSpanId())
                  .isEqualTo(producerSpan.getSpanContext().getSpanId());
              assertThat(link.getSpanContext().getTraceFlags())
                  .isEqualTo(producerSpan.getSpanContext().getTraceFlags());
              assertThat(link.getSpanContext().getTraceState())
                  .isEqualTo(producerSpan.getSpanContext().getTraceState());
              assertThat(link.getAttributes().asMap())
                  .containsOnlyKeys(stringKey("kafka.message.key"), longKey("kafka.offset"));
              assertThat(link.getAttributes().get(stringKey("kafka.message.key")))
                  .isEqualTo(producerSpan.getAttributes().get(stringKey("kafka.message.key")));
              assertThat(link.getAttributes().get(longKey("kafka.offset")))
                  .isEqualTo(producerSpan.getAttributes().get(longKey("kafka.offset")));
            });
      }
    };
  }

  // the offset and the message key stay on the links even when the batch carries a single record,
  // because they are only recommended on spans that describe a single message operation
  protected static LinkData recordLink(SpanData producerSpan) {

    return LinkData.create(
        asRemote(producerSpan.getSpanContext()),
        Attributes.builder()
            .put(longKey("kafka.offset"), producerSpan.getAttributes().get(longKey("kafka.offset")))
            .put(
                stringKey("kafka.message.key"),
                producerSpan.getAttributes().get(stringKey("kafka.message.key")))
            .build());
  }
}
