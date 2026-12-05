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
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import io.nats.client.Connection;
import io.nats.client.Dispatcher;
import io.nats.client.Message;
import io.nats.client.Options;
import io.nats.client.Subscription;
import io.nats.client.impl.Headers;
import io.nats.client.impl.NatsMessage;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.SpanDataAssert;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@SuppressWarnings("deprecation") // using deprecated semconv
public abstract class AbstractNatsRequestTest extends AbstractNatsTest {

  private int clientId;
  private Subscription subscription;

  protected abstract Connection createConnection(Options options)
      throws IOException, InterruptedException;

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
    testing()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("parent").hasNoParent(),
                span ->
                    span.hasName("request sub")
                        .hasKind(SpanKind.PRODUCER)
                        .hasParent(trace.getSpan(0))
                        .hasAttributesSatisfyingExactly(
                            messagingAttributes("request", "sub", clientId))));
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
    CountDownLatch requestReceived = new CountDownLatch(1);
    CountDownLatch releaseResponse = new CountDownLatch(1);
    Dispatcher dispatcher =
        connection
            .createDispatcher(m -> {
              requestReceived.countDown();
              try {
                if (!releaseResponse.await(10, SECONDS)) {
                  throw new IllegalStateException("response was not released");
                }
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
              }
              connection.publish(m.getReplyTo(), m.getData());
            })
            .subscribe("sub");
    cleanup.deferCleanup(() -> connection.closeDispatcher(dispatcher));

    // when
    ContextKey<String> key = ContextKey.named("request-caller");
    CompletableFuture<Message> message;
    CompletableFuture<String> callback;
    try (Scope ignored = Context.root().with(key, "caller").makeCurrent()) {
      message = testing().runWithSpan("parent", () -> connection.request("sub", new byte[] {0}));
      callback = message.thenApply(response -> Context.current().get(key));
    }
    assertThat(requestReceived.await(10, SECONDS)).isTrue();
    releaseResponse.countDown();

    // then
    assertPublishReceiveSpansSameTrace();
    assertTraceparentHeader(subscription);
    assertThat(message).isCompletedWithValueMatching(Objects::nonNull);
    assertThat(callback)
        .isCompletedWithValue(testing() instanceof AgentInstrumentationExtension ? "caller" : null);
    assertThat(message.cancel(false)).isFalse();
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
    assertCancellationPublishSpan();
    assertTraceparentHeader(subscription);
    assertThat(message).isCompletedExceptionally();
    assertProducerMetrics("request", "sub", CancellationException.class.getName());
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
    assertCancellationPublishSpan();
    assertTraceparentHeader(subscription);
    assertThat(message).isCompletedExceptionally();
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
    assertCancellationPublishSpan();
    assertTraceparentHeader(subscription);
    assertThat(response).isCompletedExceptionally();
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
    assertCancellationPublishSpan();
    assertTraceparentHeader(subscription);
    assertThat(response).isCompletedExceptionally();
  }

  @ParameterizedTest
  @CsvSource({
    "0, false", "1, false", "2, false",
    "3, false", "4, false", "5, false",
    "0, true", "1, true", "2, true",
    "3, true", "4, true", "5, true"
  })
  @SuppressWarnings("Interruption") // exercise both cancellation flags
  void testCancelRequestFuture(int overload, boolean oldRequestStyle)
      throws IOException, InterruptedException, TimeoutException {
    connection.flush(Duration.ofSeconds(10));
    Options.Builder options =
        Options.builder()
            .server(connection.getConnectedUrl())
            .requestCleanupInterval(Duration.ofSeconds(1));
    if (oldRequestStyle) {
      options.oldRequestStyle();
    }
    Connection requester = createConnection(options.build());
    cleanup.deferCleanup(requester);
    ContextKey<String> key = ContextKey.named("request-caller");
    CompletableFuture<Message> response;
    try (Scope ignored = Context.current().with(key, "caller").makeCurrent()) {
      response =
          testing()
              .runWithSpan(
                  "parent",
                  () -> {
                    Duration timeout = Duration.ofMinutes(1);
                    NatsMessage message = NatsMessage.builder().subject("sub").data("x").build();
                    switch (overload) {
                      case 0:
                        return requester.request("sub", new byte[] {0});
                      case 1:
                        return requester.request("sub", new Headers(), new byte[] {0});
                      case 2:
                        return requester.request(message);
                      case 3:
                        return requester.requestWithTimeout("sub", new byte[] {0}, timeout);
                      case 4:
                        return requester.requestWithTimeout(
                            "sub", new Headers(), new byte[] {0}, timeout);
                      default:
                        return requester.requestWithTimeout(message, timeout);
                    }
                  });
    }
    CompletableFuture<Message> callback =
        response.whenComplete((message, error) -> {
          assertThat(message).isNull();
          assertThat(error).isInstanceOf(CancellationException.class).hasMessage(null);
          assertThat(Context.current().get(key))
              .isEqualTo(
                  testing() instanceof AgentInstrumentationExtension ? "caller" : "canceller");
          testing().runWithSpan("callback", () -> {});
        });

    try (Scope ignored = Context.current().with(key, "canceller").makeCurrent()) {
      testing()
          .runWithSpan(
              "canceller",
              () -> {
                assertThat(response.cancel(oldRequestStyle)).isTrue();
                assertThat(response.cancel(!oldRequestStyle)).isTrue();
                assertThat(Context.current().get(key)).isEqualTo("canceller");
              });
    }
    assertThat(response).isCancelled();
    assertThat(callback).isCompletedExceptionally();
    // The SDK removes cancelled requests on its cleanup timer; timeout requests remain pending
    // for a minute if cancellation only reaches an instrumentation-dependent stage.
    await()
        .untilAsserted(
            () -> assertThat(requester.getStatistics().getOutstandingRequests()).isZero());
    if (testing() instanceof AgentInstrumentationExtension) {
      testing()
          .waitAndAssertTraces(
              trace ->
                  trace.hasSpansSatisfyingExactly(
                      span -> span.hasName("parent").hasNoParent(),
                      span ->
                          span.hasName("request sub")
                              .hasKind(SpanKind.PRODUCER)
                              .hasParent(trace.getSpan(0))
                              .hasException(new CancellationException()),
                      span -> span.hasName("callback").hasParent(trace.getSpan(0))),
              trace ->
                  trace.hasSpansSatisfyingExactly(span -> span.hasName("canceller").hasNoParent()));
    } else {
      testing()
          .waitAndAssertTraces(
              trace ->
                  trace.hasSpansSatisfyingExactly(
                      span -> span.hasName("parent").hasNoParent(),
                      span ->
                          span.hasName("request sub")
                              .hasKind(SpanKind.PRODUCER)
                              .hasParent(trace.getSpan(0))
                              .hasException(new CancellationException())),
              trace ->
                  trace.hasSpansSatisfyingExactly(
                      span -> span.hasName("canceller").hasNoParent(),
                      span -> span.hasName("callback").hasParent(trace.getSpan(0))));
    }
    assertProducerMetrics("request", "sub", CancellationException.class.getName());
  }

  @Test
  void testCancelOldStyleRequestUnsubscribes()
      throws IOException, InterruptedException, TimeoutException {
    connection.flush(Duration.ofSeconds(10));
    Connection requester =
        createConnection(
            Options.builder().server(connection.getConnectedUrl()).oldRequestStyle().build());
    cleanup.deferCleanup(requester);
    CompletableFuture<Message> response =
        requester.requestWithTimeout("sub", new byte[] {0}, Duration.ofMinutes(1));
    Message request = subscription.nextMessage(Duration.ofSeconds(10));
    assertThat(request).isNotNull();
    assertThat(response.cancel(false)).isTrue();
    requester.flush(Duration.ofSeconds(10));

    // A cancelled old-style request must remove its dedicated reply subscription. The server
    // rejects this probe immediately with "no responders", rather than waiting for its timeout.
    CompletableFuture<Message> probe =
        requester.requestWithTimeout(request.getReplyTo(), new byte[] {0}, Duration.ofMinutes(1));
    assertThatThrownBy(() -> probe.get(5, SECONDS)).isInstanceOf(CancellationException.class);
    testing()
        .waitAndAssertTraces(
            trace ->
                trace.hasSpansSatisfyingExactly(span ->
                    span.hasName("request sub")
                        .hasNoParent()
                        .hasException(new CancellationException())),
            trace ->
                trace.hasSpansSatisfyingExactly(span ->
                    span.hasName("request _INBOX.")
                        .hasNoParent()
                        .hasException(new CancellationException())),
            trace ->
                trace.hasSpansSatisfyingExactly(span ->
                    span.hasName("process _INBOX.").hasKind(SpanKind.CONSUMER).hasNoParent()));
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

  private void assertCancellationPublishSpan() {
    assertExceptionPublishSpan(
        new CancellationException(
            "Future cancelled, response not registered in time, check connection status."));
  }

  private void assertExceptionPublishSpan(Throwable exception) {
    testing()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("parent").hasNoParent(),
                span ->
                    span.hasName("request sub")
                        .hasKind(SpanKind.PRODUCER)
                        .hasParent(trace.getSpan(0))
                        .hasException(exception)
                        .hasAttributesSatisfyingExactly(
                            messagingAttributes(
                                "request",
                                "sub",
                                clientId,
                                equalTo(ERROR_TYPE, exception.getClass().getName())))));
  }
}
