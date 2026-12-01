/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kafkastreams.v0_11;

import static io.opentelemetry.instrumentation.testing.util.TelemetryDataUtil.orderByRootSpanName;
import static java.util.Arrays.asList;
import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;
import static java.util.Collections.singletonMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.RETURNS_DEFAULTS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.MockMakers;

@DisabledIfSystemProperty(named = "testLatestDeps", matches = "true")
class KafkaStreamsLegacyStandbyTest {

  @RegisterExtension
  static final AgentInstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  @SuppressWarnings({"unchecked", "removal"})
  void updateMarksOnlyRestoredRecordsBeforeStateManagerTraversesThem()
      throws ReflectiveOperationException {
    TopicPartition partition = new TopicPartition("standby-topic", 0);
    ConsumerRecord<byte[], byte[]> restored =
        new ConsumerRecord<>(partition.topic(), 0, 0, new byte[] {1}, new byte[] {2});
    ConsumerRecord<byte[], byte[]> raw =
        new ConsumerRecord<>(partition.topic(), 0, 1, new byte[] {3}, new byte[] {4});
    ConsumerRecords<byte[], byte[]> batch =
        new ConsumerRecords<>(singletonMap(partition, asList(restored, raw)));
    List<ConsumerRecord<byte[], byte[]>> records = batch.records(partition);
    List<ConsumerRecord<byte[], byte[]>> restoreRecords =
        new ConsumerRecords<>(singletonMap(partition, singletonList(restored))).records(partition);

    // The legacy update API is absent from current Kafka Streams.
    Class<?> taskType = Class.forName("org.apache.kafka.streams.processor.internals.StandbyTask");
    Object task =
        mock(
            taskType,
            withSettings().mockMaker(MockMakers.SUBCLASS).defaultAnswer(CALLS_REAL_METHODS));
    Field stateManager = taskType.getSuperclass().getDeclaredField("stateMgr");
    stateManager.setAccessible(true);
    Object manager =
        mock(
            stateManager.getType(),
            invocation -> {
              if (invocation.getMethod().getName().equals("updateStandbyStates")) {
                List<ConsumerRecord<byte[], byte[]>> handedOffRecords = invocation.getArgument(1);
                assertThat(handedOffRecords.get(0)).isSameAs(restored);
                testing.runWithSpan("restore list", () -> {});
                handedOffRecords.forEach(
                    record -> testing.runWithSpan("restore iterator", () -> {}));
                testing.runWithSpan("restore after", () -> {});
                return emptyList();
              }
              return RETURNS_DEFAULTS.answer(invocation);
            });
    stateManager.set(task, manager);
    Method update = taskType.getMethod("update", TopicPartition.class, List.class);

    assertThat((List<?>) update.invoke(task, partition, restoreRecords)).isEmpty();
    records.forEach(record -> testing.runWithSpan("remaining", () -> {}));
    testing.runWithSpan("after update", () -> {});

    testing.waitAndAssertSortedTraces(
        orderByRootSpanName(
            "restore list",
            "restore iterator",
            "restore after",
            "remaining",
            "process standby-topic",
            "after update"),
        trace ->
            trace.hasSpansSatisfyingExactly(span -> span.hasName("restore list").hasNoParent()),
        trace ->
            trace.hasSpansSatisfyingExactly(span -> span.hasName("restore iterator").hasNoParent()),
        trace ->
            trace.hasSpansSatisfyingExactly(span -> span.hasName("restore after").hasNoParent()),
        trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("remaining").hasNoParent()),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span ->
                    span.hasName("process standby-topic").hasKind(SpanKind.CONSUMER).hasNoParent(),
                span -> span.hasName("remaining").hasParent(trace.getSpan(0))),
        trace ->
            trace.hasSpansSatisfyingExactly(span -> span.hasName("after update").hasNoParent()));
  }
}
