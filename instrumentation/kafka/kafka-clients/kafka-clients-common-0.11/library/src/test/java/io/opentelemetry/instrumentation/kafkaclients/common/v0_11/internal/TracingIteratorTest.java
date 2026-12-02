/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static java.util.Arrays.asList;
import static java.util.Collections.singletonList;

import io.opentelemetry.api.impl.InstrumentationUtil;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.internal.SpanKey;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import java.util.Iterator;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TracingIteratorTest {

  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  private final Instrumenter<KafkaProcessRequest, Void> instrumenter =
      new KafkaInstrumenterFactory(
              testing.getOpenTelemetry(), "io.opentelemetry.kafka-clients-common-0.11")
          .createConsumerProcessInstrumenter();

  @Test
  void savedPollContextTakesPrecedence() {
    ConsumerRecord<String, String> record = new ConsumerRecord<>("orders", 0, 1, "key", "value");
    Iterator<ConsumerRecord<String, String>> iterator =
        testing.runWithSpan(
            "poll parent",
            () ->
                TracingIterator.wrap(
                    singletonList(record).iterator(),
                    instrumenter,
                    () -> true,
                    KafkaConsumerContextUtil.create(Context.current(), null, null, null)));

    testing.runWithSpan(
        "application",
        () -> {
          Context parentContext = Context.current();
          iterator.forEachRemaining(actual -> {
            assertThat(actual).isSameAs(record);
            testing.runWithSpan("work", () -> {});
          });
          assertThat(Context.current()).isSameAs(parentContext);
        });

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("poll parent").hasNoParent(),
                span -> span.hasName("process orders").hasParent(trace.getSpan(0)),
                span -> span.hasName("work").hasParent(trace.getSpan(1))),
        trace ->
            trace.hasSpansSatisfyingExactly(span -> span.hasName("application").hasNoParent()));
  }

  @Test
  void resolvesAmbientParentForEachRecord() {
    ConsumerRecord<String, String> first = new ConsumerRecord<>("orders", 0, 1, "first", "value");
    ConsumerRecord<String, String> second = new ConsumerRecord<>("orders", 0, 2, "second", "value");
    Iterator<ConsumerRecord<String, String>> iterator =
        TracingIterator.wrap(
            asList(first, second).iterator(),
            instrumenter,
            () -> true,
            KafkaConsumerContextUtil.create(null, null, null, null));

    testing.runWithSpan(
        "first parent",
        () -> {
          Context parentContext = Context.current();
          assertThat(iterator.next()).isSameAs(first);
          assertThat(iterator.hasNext()).isTrue();
          assertThat(Context.current()).isSameAs(parentContext);
        });
    testing.runWithSpan(
        "second parent",
        () -> {
          Context parentContext = Context.current();
          assertThat(iterator.next()).isSameAs(second);
          assertThat(iterator.hasNext()).isFalse();
          assertThat(Context.current()).isSameAs(parentContext);
        });

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("first parent").hasNoParent(),
                span -> span.hasName("process orders").hasParent(trace.getSpan(0))),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("second parent").hasNoParent(),
                span -> span.hasName("process orders").hasParent(trace.getSpan(0))));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void pollOwnedProcessingPreservesSuppression(boolean explicitSuppression) {
    testing.runWithSpan(
        "poll parent",
        () -> {
          if (explicitSuppression) {
            InstrumentationUtil.suppressInstrumentation(
                () -> assertProcessingSuppressed(Context.current()));
          } else {
            Context parentContext = Context.current();
            assertProcessingSuppressed(
                SpanKey.CONSUMER_PROCESS.storeInContext(
                    parentContext, Span.fromContext(parentContext)));
          }
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span -> span.hasName("poll parent").hasNoParent()));
  }

  private void assertProcessingSuppressed(Context parentContext) {
    ConsumerRecord<String, String> record = new ConsumerRecord<>("orders", 0, 1, "key", "value");
    KafkaConsumerContextUtil.setRawProcessingEligibility(record, () -> true);
    Iterator<ConsumerRecord<String, String>> iterator =
        TracingIterator.wrap(
            singletonList(record).iterator(),
            instrumenter,
            () -> true,
            KafkaConsumerContextUtil.create(parentContext, null, null, null));

    Context callerContext = Context.current();
    assertThat(iterator.next()).isSameAs(record);
    assertThat(Context.current()).isSameAs(callerContext);
    assertThat(iterator.hasNext()).isFalse();
  }

  @Test
  void pollOwnedProcessingPreservesCustomContext() {
    ContextKey<String> key = ContextKey.named("test-custom-value");
    ConsumerRecord<String, String> record = new ConsumerRecord<>("orders", 0, 1, "key", "value");
    KafkaConsumerContextUtil.setRawProcessingEligibility(record, () -> true);

    testing.runWithSpan(
        "poll parent",
        () -> {
          Context parentContext = Context.current().with(key, "poll value");
          Iterator<ConsumerRecord<String, String>> iterator =
              TracingIterator.wrap(
                  singletonList(record).iterator(),
                  instrumenter,
                  () -> true,
                  KafkaConsumerContextUtil.create(parentContext, null, null, null));

          try (Scope ignored = Context.root().with(key, "application value").makeCurrent()) {
            iterator.forEachRemaining(actual -> {
              assertThat(actual).isSameAs(record);
              assertThat(Context.current().get(key)).isEqualTo("poll value");
              testing.runWithSpan("work", () -> {});
            });
            assertThat(Context.current().get(key)).isEqualTo("application value");
          }
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("poll parent").hasNoParent(),
            span -> span.hasName("process orders").hasParent(trace.getSpan(0)),
            span -> span.hasName("work").hasParent(trace.getSpan(1))));
  }
}
