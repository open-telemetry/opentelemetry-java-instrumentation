/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.nats.v2_17;

import static io.opentelemetry.instrumentation.nats.v2_17.NatsTestHelper.assertTraceparentHeader;
import static io.opentelemetry.instrumentation.nats.v2_17.NatsTestHelper.messagingAttributes;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static java.util.Arrays.asList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import io.nats.client.Dispatcher;
import io.nats.client.Message;
import io.nats.client.Subscription;
import io.nats.client.impl.Headers;
import io.nats.client.impl.NatsMessage;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.sdk.testing.assertj.SpanDataAssert;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@SuppressWarnings("deprecation") // using deprecated semconv
public abstract class AbstractNatsRequestTest extends AbstractNatsTest {

  private int clientId;
  private Subscription subscription;

  @BeforeEach
  void beforeEach() {
    clientId = connection.getServerInfo().getClientId();
    subscription = connection.subscribe("sub");
    cleanup.deferCleanup(() -> subscription.drain(Duration.ofSeconds(10)));
  }

  @Test
  void testRequestTimeout() throws InterruptedException {
    // when
    Message message =
        testing()
            .runWithSpan(
                "parent", () -> connection.request("sub", new byte[] {0}, Duration.ofSeconds(1)));

    // then
    assertThat(message).isNull();
    assertRequestSpan(null);
    assertTraceparentHeader(subscription);
    assertProducerMetrics("request", "sub", null);
  }

  @Test
  void testRequestBody() throws InterruptedException {
    // given
    Dispatcher dispatcher =
        connection
            .createDispatcher(m -> connection.publish(m.getReplyTo(), m.getData()))
            .subscribe("sub");
    cleanup.deferCleanup(() -> connection.closeDispatcher(dispatcher));

    // when
    Message message =
        testing()
            .runWithSpan(
                "parent", () -> connection.request("sub", new byte[] {0}, Duration.ofSeconds(10)));
    // then
    assertThat(message).isNotNull();
    assertPublishReceiveSpansSameTrace();
    assertTraceparentHeader(subscription);
  }

  @Test
  void testRequestHeadersBody() throws InterruptedException {
    // given
    Dispatcher dispatcher =
        connection
            .createDispatcher(m -> connection.publish(m.getReplyTo(), new Headers(), m.getData()))
            .subscribe("sub");
    cleanup.deferCleanup(() -> connection.closeDispatcher(dispatcher));

    // when
    Message message =
        testing()
            .runWithSpan(
                "parent",
                () ->
                    connection.request(
                        "sub", new Headers(), new byte[] {0}, Duration.ofSeconds(10)));
    // then
    assertThat(message).isNotNull();
    assertPublishReceiveSpansSameTrace();
    assertTraceparentHeader(subscription);
  }

  @Test
  void testRequestMessage() throws InterruptedException {
    // given
    Dispatcher dispatcher =
        connection
            .createDispatcher(m -> connection.publish(m.getReplyTo(), m.getData()))
            .subscribe("sub");
    cleanup.deferCleanup(() -> connection.closeDispatcher(dispatcher));
    NatsMessage message = NatsMessage.builder().subject("sub").data("x").build();

    // when
    Message response =
        testing().runWithSpan("parent", () -> connection.request(message, Duration.ofSeconds(10)));
    // then
    assertThat(response).isNotNull();
    assertPublishReceiveSpansSameTrace();
    assertTraceparentHeader(subscription);
  }

  @Test
  void testRequestMessageHeaders() throws InterruptedException {
    // given
    Dispatcher dispatcher =
        connection
            .createDispatcher(m -> connection.publish(m.getReplyTo(), new Headers(), m.getData()))
            .subscribe("sub");
    cleanup.deferCleanup(() -> connection.closeDispatcher(dispatcher));
    NatsMessage message =
        NatsMessage.builder().subject("sub").headers(new Headers()).data("x").build();

    // when
    Message response =
        testing().runWithSpan("parent", () -> connection.request(message, Duration.ofSeconds(10)));
    // then
    assertThat(response).isNotNull();
    assertPublishReceiveSpansSameTrace();
    assertTraceparentHeader(subscription);
  }

  @Test
  void testRequestFutureBody() throws InterruptedException {
    // given
    Dispatcher dispatcher =
        connection
            .createDispatcher(m -> connection.publish(m.getReplyTo(), m.getData()))
            .subscribe("sub");
    cleanup.deferCleanup(() -> connection.closeDispatcher(dispatcher));

    // when
    CompletableFuture<Message> message =
        testing().runWithSpan("parent", () -> connection.request("sub", new byte[] {0}));

    // then
    assertPublishReceiveSpansSameTrace();
    assertTraceparentHeader(subscription);
    assertThat(message).isCompletedWithValueMatching(Objects::nonNull);
  }

  @Test
  void testRequestFutureHeadersBody() throws InterruptedException {
    // given
    Dispatcher dispatcher =
        connection
            .createDispatcher(m -> connection.publish(m.getReplyTo(), new Headers(), m.getData()))
            .subscribe("sub");
    cleanup.deferCleanup(() -> connection.closeDispatcher(dispatcher));

    // when
    CompletableFuture<Message> message =
        testing()
            .runWithSpan("parent", () -> connection.request("sub", new Headers(), new byte[] {0}));

    // then
    assertPublishReceiveSpansSameTrace();
    assertTraceparentHeader(subscription);
    assertThat(message).isCompletedWithValueMatching(Objects::nonNull);
  }

  @Test
  void testRequestFutureMessage() throws InterruptedException {
    // given
    Dispatcher dispatcher =
        connection
            .createDispatcher(m -> connection.publish(m.getReplyTo(), m.getData()))
            .subscribe("sub");
    cleanup.deferCleanup(() -> connection.closeDispatcher(dispatcher));
    NatsMessage message = NatsMessage.builder().subject("sub").data("x").build();

    // when
    CompletableFuture<Message> response =
        testing().runWithSpan("parent", () -> connection.request(message));

    // then
    assertPublishReceiveSpansSameTrace();
    assertTraceparentHeader(subscription);
    assertThat(response).isCompletedWithValueMatching(Objects::nonNull);
  }

  @Test
  void testRequestFutureMessageHeaders() throws InterruptedException {
    // given
    Dispatcher dispatcher =
        connection
            .createDispatcher(m -> connection.publish(m.getReplyTo(), new Headers(), m.getData()))
            .subscribe("sub");
    cleanup.deferCleanup(() -> connection.closeDispatcher(dispatcher));
    NatsMessage message =
        NatsMessage.builder().subject("sub").headers(new Headers()).data("x").build();

    // when
    CompletableFuture<Message> response =
        testing().runWithSpan("parent", () -> connection.request(message));

    // then
    assertPublishReceiveSpansSameTrace();
    assertTraceparentHeader(subscription);
    assertThat(response).isCompletedWithValueMatching(Objects::nonNull);
  }

  @Test
  void testRequestTimeoutFutureBody() throws InterruptedException {
    // when
    CompletableFuture<Message> message =
        testing()
            .runWithSpan(
                "parent",
                () -> connection.requestWithTimeout("sub", new byte[] {0}, Duration.ofSeconds(1)));

    // then
    assertTimedOutRequest(message);
    assertProducerMetrics("request", "sub", null);
  }

  @Test
  void testRequestTimeoutFutureHeadersBody() throws InterruptedException {
    // when
    CompletableFuture<Message> message =
        testing()
            .runWithSpan(
                "parent",
                () ->
                    connection.requestWithTimeout(
                        "sub", new Headers(), new byte[] {0}, Duration.ofSeconds(1)));

    // then
    assertTimedOutRequest(message);
  }

  @Test
  void testRequestTimeoutFutureMessage() throws InterruptedException {
    // given
    NatsMessage message = NatsMessage.builder().subject("sub").data("x").build();

    // when
    CompletableFuture<Message> response =
        testing()
            .runWithSpan(
                "parent", () -> connection.requestWithTimeout(message, Duration.ofSeconds(1)));

    // then
    assertTimedOutRequest(response);
  }

  @Test
  void testRequestTimeoutFutureMessageHeaders() throws InterruptedException {
    // given
    NatsMessage message =
        NatsMessage.builder().subject("sub").headers(new Headers()).data("x").build();

    // when
    CompletableFuture<Message> response =
        testing()
            .runWithSpan(
                "parent", () -> connection.requestWithTimeout(message, Duration.ofSeconds(1)));

    // then
    assertTimedOutRequest(response);
  }

  @Test
  void testCancelRequestFutureAfterDelivery() throws InterruptedException {
    CompletableFuture<Message> response =
        testing().runWithSpan("parent", () -> connection.request("sub", new byte[] {0}));

    assertTraceparentHeader(subscription);
    assertThat(testing().spans()).extracting(SpanData::getName).containsExactly("parent");
    assertThat(response.cancel(false)).isTrue();
    assertThat(response).isCancelled();
    assertRequestSpan(null);
    assertProducerMetrics("request", "sub", null);
  }

  @Test
  void testRequestFutureRejectsOversizedPayload() {
    byte[] payload = new byte[Math.toIntExact(connection.getMaxPayload()) + 1];

    IllegalArgumentException exception =
        catchThrowableOfType(
            () ->
                testing()
                    .runWithSpan("parent", () -> connection.request("sub", new Headers(), payload)),
            IllegalArgumentException.class);

    assertThat(exception).hasMessageStartingWith("Message payload size");
    assertRequestSpan(exception);
    assertProducerMetrics("request", "sub", IllegalArgumentException.class.getName());
  }

  private void assertPublishReceiveSpansSameTrace() {
    testing()
        .waitAndAssertTraces(trace -> {
          List<Consumer<SpanDataAssert>> asserts =
              new ArrayList<>(
                  asList(
                      // publisher: parent + publish
                      span -> span.hasName("parent").hasNoParent(),
                      span ->
                          span.hasName("request sub")
                              .hasKind(SpanKind.PRODUCER)
                              .hasParent(trace.getSpan(0))
                              .hasAttributesSatisfyingExactly(
                                  messagingAttributes("request", "sub", clientId)),
                      // subscriber: process + publish(response)
                      span ->
                          span.hasName("process sub")
                              .hasKind(SpanKind.CONSUMER)
                              .hasParent(trace.getSpan(1)),
                      span ->
                          span.hasName("publish _INBOX.")
                              .hasKind(SpanKind.PRODUCER)
                              .hasParent(trace.getSpan(2)),
                      // publisher: process
                      span ->
                          span.hasName("process _INBOX.")
                              .hasKind(SpanKind.CONSUMER)
                              .hasParent(trace.getSpan(3))
                              .hasAttributesSatisfyingExactly(
                                  messagingAttributes("process", "(temporary)", clientId))));

          trace.hasSpansSatisfyingExactly(asserts);
        });
  }

  private void assertTimedOutRequest(CompletableFuture<Message> response)
      throws InterruptedException {
    assertTraceparentHeader(subscription);
    assertThat(response.handle((message, error) -> error))
        .succeedsWithin(Duration.ofSeconds(10))
        .satisfies(error ->
            assertThat(error)
                .isInstanceOf(CancellationException.class)
                .hasMessageStartingWith("Future cancelled, response not registered in time"));
    assertRequestSpan(null);
  }

  private void assertRequestSpan(Throwable exception) {
    String errorType = exception == null ? null : exception.getClass().getName();
    testing()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("parent").hasNoParent(),
                span -> {
                  span.hasName("request sub")
                      .hasKind(SpanKind.PRODUCER)
                      .hasParent(trace.getSpan(0))
                      .hasAttributesSatisfyingExactly(
                          messagingAttributes(
                              "request", "sub", clientId, equalTo(ERROR_TYPE, errorType)));
                  if (exception != null) {
                    span.hasException(exception);
                  }
                }));
  }
}
