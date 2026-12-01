/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.kafkaclients.v2_6.internal;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.internal.SpanKey;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaConsumerContextUtil;
import io.opentelemetry.sdk.testing.junit5.OpenTelemetryExtension;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class KafkaConsumerContextUtilTest {

  @RegisterExtension static final OpenTelemetryExtension testing = OpenTelemetryExtension.create();

  @Test
  void copiedPollRecordSharesProcessingOwnershipUntilTheNextPoll() {
    ConsumerRecord<String, String> original = new ConsumerRecord<>("orders", 0, 1, "key", "value");
    ConsumerRecord<String, String> copy = new ConsumerRecord<>("orders", 0, 1, "key", "value");
    KafkaConsumerContextUtil.recordPoll(
        original, KafkaConsumerContextUtil.create(Context.current(), null, null, null));
    KafkaConsumerContextUtil.copy(original, copy);

    KafkaConsumerContextUtil.markProcessingOwnedOutsideKafkaClient(copy);

    assertThat(KafkaConsumerContextUtil.getRawProcessingEligibility(original).getAsBoolean())
        .isFalse();
    assertThat(KafkaConsumerContextUtil.getRawProcessingEligibility(copy).getAsBoolean()).isFalse();

    KafkaConsumerContextUtil.recordPoll(
        original, KafkaConsumerContextUtil.create(Context.current(), null, null, null));

    assertThat(KafkaConsumerContextUtil.getRawProcessingEligibility(original).getAsBoolean())
        .isTrue();
    assertThat(KafkaConsumerContextUtil.getRawProcessingEligibility(copy).getAsBoolean()).isFalse();
  }

  @Test
  void restoresProcessParentWithoutSuppressionMarker() {
    Span parentSpan =
        testing.getOpenTelemetry().getTracer("test").spanBuilder("parent").startSpan();
    Span processSpan =
        testing.getOpenTelemetry().getTracer("test").spanBuilder("process").startSpan();
    try {
      Context parentContext = Context.root().with(parentSpan);
      Context processContext =
          KafkaConsumerContextUtil.withProcessParentSpan(
              SpanKey.CONSUMER_PROCESS.storeInContext(parentContext.with(processSpan), processSpan),
              parentContext);

      Context restored = KafkaConsumerContextUtil.withoutLeakedProcessSpan(processContext);

      assertThat(Span.fromContext(restored)).isSameAs(parentSpan);
      assertThat(Span.fromContext(restored).isRecording()).isTrue();
      assertThat(SpanKey.CONSUMER_PROCESS.fromContextOrNull(restored)).isNull();
    } finally {
      processSpan.end();
      parentSpan.end();
    }
  }

  @Test
  void retainsParentProcessSuppressionWhenRestoringLeakedProcessSpan() {
    Span parentSpan =
        testing.getOpenTelemetry().getTracer("test").spanBuilder("parent").startSpan();
    Span processSpan =
        testing.getOpenTelemetry().getTracer("test").spanBuilder("process").startSpan();
    try {
      Context parentContext =
          SpanKey.CONSUMER_PROCESS.storeInContext(Context.root().with(parentSpan), parentSpan);
      Context processContext =
          KafkaConsumerContextUtil.withProcessParentSpan(
              SpanKey.CONSUMER_PROCESS.storeInContext(parentContext.with(processSpan), processSpan),
              parentContext);

      Context restored = KafkaConsumerContextUtil.withoutLeakedProcessSpan(processContext);

      assertThat(Span.fromContext(restored)).isSameAs(parentSpan);
      assertThat(SpanKey.CONSUMER_PROCESS.fromContextOrNull(restored)).isSameAs(parentSpan);
    } finally {
      processSpan.end();
      parentSpan.end();
    }
  }

  @Test
  void preservesInheritedReceiveOperationWhenThereIsNoLeakedProcessSpan() {
    Context context = KafkaConsumerContextUtil.withReceiveOperation(Context.current(), true);

    assertThat(
            KafkaConsumerContextUtil.hasReceiveOperation(
                KafkaConsumerContextUtil.withoutLeakedProcessSpan(context)))
        .isTrue();
  }

  @Test
  void leavesUnrelatedCurrentSpanUntouched() {
    Span parentSpan =
        testing.getOpenTelemetry().getTracer("test").spanBuilder("parent").startSpan();
    Span processSpan =
        testing.getOpenTelemetry().getTracer("test").spanBuilder("process").startSpan();
    Span unrelatedSpan =
        testing.getOpenTelemetry().getTracer("test").spanBuilder("unrelated").startSpan();
    try {
      Context parentContext = Context.root().with(parentSpan);
      Context processContext =
          KafkaConsumerContextUtil.withProcessParentSpan(
              parentContext.with(processSpan), parentContext);
      Context unrelatedContext = processContext.with(unrelatedSpan);

      assertThat(KafkaConsumerContextUtil.withoutLeakedProcessSpan(unrelatedContext))
          .isSameAs(unrelatedContext);
    } finally {
      unrelatedSpan.end();
      processSpan.end();
      parentSpan.end();
    }
  }
}
