/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.nats.v2_17;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_DESTINATION_NAME;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_DESTINATION_TEMPLATE;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_OPERATION_NAME;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_OPERATION_TYPE;

import io.nats.client.Connection;
import io.nats.client.Nats;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.AttributeAssertion;
import java.io.IOException;
import java.time.Duration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

@SuppressWarnings("deprecation") // using deprecated semconv
abstract class AbstractNatsTest {

  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.nats-2.17";
  private static final double[] DURATION_BUCKETS = {
    0.005, 0.01, 0.025, 0.05, 0.075, 0.1, 0.25, 0.5, 0.75, 1.0, 2.5, 5.0, 7.5, 10.0
  };

  @RegisterExtension static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  static Connection connection;

  protected abstract InstrumentationExtension testing();

  void assertProducerMetrics(String operationName, String destination, String errorType) {

    testing()
        .waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            "messaging.client.operation.duration",
            metrics ->
                metrics.satisfiesExactly(metric ->
                    assertThat(metric)
                        .hasUnit("s")
                        .hasDescription(
                            "Duration of messaging operation initiated by a producer or consumer client.")
                        .hasHistogramPointsSatisfying(point ->
                            point
                                .hasSumGreaterThan(0)
                                .hasAttributesSatisfyingExactly(
                                    equalTo(MESSAGING_OPERATION_NAME, operationName),
                                    equalTo(stringKey("messaging.system.name"), "nats"),
                                    equalTo(ERROR_TYPE, errorType),
                                    equalTo(MESSAGING_DESTINATION_NAME, destination),
                                    equalTo(MESSAGING_OPERATION_TYPE, "send"))
                                .hasBucketBoundaries(DURATION_BUCKETS))));
    testing()
        .waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            "messaging.client.sent.messages",
            metrics ->
                metrics.satisfiesExactly(metric ->
                    assertThat(metric)
                        .hasUnit("{message}")
                        .hasDescription(
                            "Number of messages producer attempted to send to the broker.")
                        .hasLongSumPointsSatisfying(point ->
                            point
                                .hasValue(1)
                                .hasAttributesSatisfyingExactly(
                                    equalTo(MESSAGING_OPERATION_NAME, operationName),
                                    equalTo(stringKey("messaging.system.name"), "nats"),
                                    equalTo(ERROR_TYPE, errorType),
                                    equalTo(MESSAGING_DESTINATION_NAME, destination)))));
  }

  void assertProcessMetrics(String destination, String errorType) {
    assertProcessMetrics(destination, null, errorType, 1);
  }

  void assertProcessMetrics(
      String destination, String destinationTemplate, String errorType, int count) {
    AttributeAssertion[] attributes = {
      equalTo(MESSAGING_OPERATION_NAME, "process"),
      equalTo(stringKey("messaging.system.name"), "nats"),
      equalTo(ERROR_TYPE, errorType),
      equalTo(MESSAGING_DESTINATION_NAME, destination),
      equalTo(MESSAGING_DESTINATION_TEMPLATE, destinationTemplate)
    };
    testing()
        .waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            "messaging.process.duration",
            metrics ->
                metrics.satisfiesExactly(metric ->
                    assertThat(metric)
                        .hasUnit("s")
                        .hasDescription("Duration of processing operation.")
                        .hasHistogramPointsSatisfying(point ->
                            point
                                .hasCount(count)
                                .hasSumGreaterThan(0)
                                .hasAttributesSatisfyingExactly(attributes)
                                .hasBucketBoundaries(DURATION_BUCKETS))));
    testing()
        .waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            "messaging.client.consumed.messages",
            metrics ->
                metrics.satisfiesExactly(metric ->
                    assertThat(metric)
                        .hasUnit("{message}")
                        .hasDescription(
                            "Number of messages that were delivered to the application.")
                        .hasLongSumPointsSatisfying(point ->
                            point.hasValue(count).hasAttributesSatisfyingExactly(attributes))));
  }

  @BeforeAll
  static void beforeAll() throws IOException, InterruptedException {
    DockerImageName natsImage = DockerImageName.parse("nats:2.11.2-alpine3.21");

    GenericContainer<?> natsContainer = new GenericContainer<>(natsImage).withExposedPorts(4222);
    cleanup.deferAfterAll(natsContainer);
    natsContainer.start();

    String host = natsContainer.getHost();
    int port = natsContainer.getMappedPort(4222);
    Connection rawConnection = Nats.connect("nats://" + host + ":" + port);
    cleanup.deferAfterAll(() -> rawConnection.drain(Duration.ZERO));
    connection = rawConnection;
  }
}
