/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jms.v3_0;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.instrumentation.api.internal.SpanKey.CONSUMER_PROCESS;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_DESTINATION_NAME;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_OPERATION_NAME;
import static java.util.Collections.emptyEnumeration;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import jakarta.jms.Message;
import jakarta.jms.MessageListener;
import jakarta.jms.Queue;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class JmsMessageListenerTest {

  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.jms-3.0";

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void sameMessageDelegationProducesOneProcessOperation() throws Exception {
    Message message = message("same");
    MessageListener inner = new TestMessageListener(ignored -> {});
    MessageListener outer = new TestMessageListener(inner::onMessage);

    outer.onMessage(message);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span -> span.hasName("process same").hasNoParent()));
    assertProcessDuration("same", 1);
  }

  @Test
  void nestedMessagesHonorProcessSpanSuppression() throws Exception {
    assertThat(Boolean.getBoolean("otel.javaagent.testing.fail-on-context-leak")).isTrue();
    Message outerMessage = message("nested");
    Message innerMessage = message("nested");
    MessageListener inner =
        new TestMessageListener(ignored -> testing.runWithSpan("inner listener", () -> {}));
    MessageListener outer =
        new TestMessageListener(ignored -> {
          testing.runWithSpan("before inner listener", () -> {});
          assertThat(CONSUMER_PROCESS.fromContextOrNull(Context.current())).isNotNull();
          inner.onMessage(innerMessage);
          testing.runWithSpan("after inner listener", () -> {});
        });

    outer.onMessage(outerMessage);

    testing.runWithSpan("after outer listener", () -> {});
    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("process nested").hasNoParent(),
                span -> span.hasName("before inner listener").hasParent(trace.getSpan(0)),
                span -> span.hasName("inner listener").hasParent(trace.getSpan(0)),
                span -> span.hasName("after inner listener").hasParent(trace.getSpan(0))),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("after outer listener").hasNoParent()));
    assertProcessDuration("nested", 1);
  }

  @Test
  void unrelatedMessagesUnderSameParentProduceIndependentProcessOperations() throws Exception {
    Message first = message("independent");
    Message second = message("independent");
    MessageListener listener = new TestMessageListener(ignored -> {});

    testing.runWithSpan(
        "caller",
        () -> {
          listener.onMessage(first);
          listener.onMessage(second);
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("caller").hasNoParent(),
            span -> span.hasName("process independent").hasParent(trace.getSpan(0)),
            span -> span.hasName("process independent").hasParent(trace.getSpan(0))));
    assertProcessDuration("independent", 2);
  }

  private static void assertProcessDuration(String destination, long count) {
    testing.waitAndAssertMetrics(
        INSTRUMENTATION_NAME,
        "messaging.process.duration",
        metrics ->
            metrics
                .singleElement()
                .satisfies(metric ->
                    assertThat(metric)
                        .hasHistogramPointsSatisfying(point ->
                            point.hasCount(count).hasAttributes(metricAttributes(destination)))));
  }

  private static Attributes metricAttributes(String destination) {
    return Attributes.of(
        MESSAGING_OPERATION_NAME,
        "process",
        stringKey("messaging.system.name"),
        "jms",
        MESSAGING_DESTINATION_NAME,
        destination);
  }

  private static Message message(String destinationName) throws Exception {
    Queue destination = mock(Queue.class);
    when(destination.getQueueName()).thenReturn(destinationName);
    Message message = mock(Message.class);
    when(message.getJMSDestination()).thenReturn(destination);
    when(message.getPropertyNames()).thenReturn(emptyEnumeration());
    return message;
  }

  private static final class TestMessageListener implements MessageListener {
    private final Consumer<Message> delegate;

    private TestMessageListener(Consumer<Message> delegate) {
      this.delegate = delegate;
    }

    @Override
    public void onMessage(Message message) {
      delegate.accept(message);
    }
  }
}
