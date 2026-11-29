/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.rocketmqclient.v4_8;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.satisfies;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Arrays.asList;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.instrumentation.api.config.IncludeExclude;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.consumer.listener.ConsumeReturnType;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.client.producer.MQProducer;
import org.apache.rocketmq.common.message.Message;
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

  @Override
  void assertProduceAndConsumeMetrics() {
    testing.waitAndAssertMetrics(
        "io.opentelemetry.rocketmq-client-4.8",
        metric -> metric.hasName("messaging.client.sent.messages"),
        metric -> metric.hasName("messaging.client.operation.duration"),
        metric -> metric.hasName("messaging.client.consumed.messages"),
        metric -> metric.hasName("messaging.process.duration"));
  }

  @Override
  void assertBatchConsumeFailureMetrics() {
    testing.waitAndAssertMetrics(
        "io.opentelemetry.rocketmq-client-4.8",
        metric ->
            metric
                .hasName("messaging.client.consumed.messages")
                .hasLongSumPointsSatisfying(point ->
                    point.hasAttributesSatisfying(
                        equalTo(ERROR_TYPE, ConsumeReturnType.FAILED.name()))),
        metric ->
            metric
                .hasName("messaging.process.duration")
                .hasHistogramPointsSatisfying(point ->
                    point.hasAttributesSatisfying(
                        equalTo(ERROR_TYPE, ConsumeReturnType.FAILED.name()))));
  }

  @Test
  void testBatchSendFailureMetrics() {
    assertThatThrownBy(() ->
            sendingProducer()
                .send(
                    asList(
                        new Message("first-topic", "one".getBytes(UTF_8)),
                        new Message("second-topic", "two".getBytes(UTF_8)))))
        .isInstanceOf(Exception.class);
    testing.waitAndAssertMetrics(
        "io.opentelemetry.rocketmq-client-4.8",
        metric ->
            metric
                .hasName("messaging.client.sent.messages")
                .hasLongSumPointsSatisfying(point ->
                    point.hasAttributesSatisfying(
                        satisfies(ERROR_TYPE, value -> value.isNotBlank()))),
        metric ->
            metric
                .hasName("messaging.client.operation.duration")
                .hasHistogramPointsSatisfying(point ->
                    point.hasAttributesSatisfying(
                        satisfies(ERROR_TYPE, value -> value.isNotBlank()))));
  }
}
