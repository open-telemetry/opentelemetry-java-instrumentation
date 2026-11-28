/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.rocketmqclient.v4_8;

import io.opentelemetry.instrumentation.api.config.IncludeExclude;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.client.producer.MQProducer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

@SuppressWarnings("deprecation") // testing instrumentation of deprecated class
class RocketMqClientTest extends AbstractRocketMqClientTest {

  @RegisterExtension
  private static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @Override
  InstrumentationExtension testing() {
    return testing;
  }

  @Override
  MQProducer configureMqProducer(DefaultMQProducer producer) {
    return RocketMqTelemetry.builder(testing.getOpenTelemetry())
        .setHeaders(
            IncludeExclude.builder()
                .setIncluded("Test-Message-*")
                .setExcluded("*-Excluded-Header")
                .build())
        .setCaptureExperimentalSpanAttributes(
            Boolean.getBoolean("test.captureExperimentalSpanAttributes"))
        .build()
        .instrument(producer);
  }

  @Override
  void configureMqPushConsumer(DefaultMQPushConsumer consumer) {
    consumer
        .getDefaultMQPushConsumerImpl()
        .registerConsumeMessageHook(
            RocketMqTelemetry.builder(testing.getOpenTelemetry())
                .setHeaders(
                    IncludeExclude.builder()
                        .setIncluded("Test-Message-*")
                        .setExcluded("*-Excluded-Header")
                        .build())
                .setCaptureExperimentalSpanAttributes(
                    Boolean.getBoolean("test.captureExperimentalSpanAttributes"))
                .build()
                .createConsumeMessageHook());
  }

  @Override
  boolean hasBatchCreateSpans() {
    return false;
  }

  @Override
  boolean isJavaagent() {
    return false;
  }

  @Test
  @Override
  void testRocketmqProduceAndConsume() throws Exception {
    super.testRocketmqProduceAndConsume();
    testing.waitAndAssertMetrics(
        "io.opentelemetry.rocketmq-client-4.8",
        metric -> metric.hasName("messaging.client.sent.messages"),
        metric -> metric.hasName("messaging.client.operation.duration"),
        metric -> metric.hasName("messaging.client.consumed.messages"),
        metric -> metric.hasName("messaging.process.duration"));
  }
}
