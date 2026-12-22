/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.runtimetelemetry.internal;

import static io.opentelemetry.instrumentation.runtimetelemetry.internal.Constants.ATTR_G1_EDEN_SPACE;
import static io.opentelemetry.instrumentation.runtimetelemetry.internal.Constants.ATTR_G1_SURVIVOR_SPACE;
import static io.opentelemetry.instrumentation.runtimetelemetry.internal.Constants.METRIC_NAME_MEMORY;
import static io.opentelemetry.instrumentation.runtimetelemetry.internal.Constants.METRIC_NAME_MEMORY_AFTER;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEFAULTS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.metrics.LongUpDownCounterBuilder;
import io.opentelemetry.api.metrics.Meter;
import io.opentelemetry.api.metrics.ObservableLongMeasurement;
import io.opentelemetry.api.metrics.ObservableLongUpDownCounter;
import io.opentelemetry.instrumentation.runtimetelemetry.internal.memory.G1HeapSummaryHandler;
import io.opentelemetry.instrumentation.runtimetelemetry.internal.threads.ThreadCountHandler;
import io.opentelemetry.sdk.metrics.SdkMeterProvider;
import io.opentelemetry.sdk.testing.assertj.MetricAssert;
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import jdk.jfr.consumer.RecordedEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class JfrStateSnapshotTest {
  @Mock private Meter meter;
  @Mock private ObservableLongUpDownCounter observable;

  @Mock(answer = Answers.RETURNS_SELF)
  private LongUpDownCounterBuilder builder;

  @Captor private ArgumentCaptor<Consumer<ObservableLongMeasurement>> callback;

  @Test
  void threadCountUsesOneSnapshotWhenAnEventArrivesBetweenMeasurements() {
    when(meter.upDownCounterBuilder(anyString())).thenReturn(builder);
    when(builder.buildWithCallback(any())).thenReturn(observable);

    try (RecordedEventHandler handler =
        ThreadCountHandler.create(meter, "jvm.thread.count"::equals)) {
      verify(builder).buildWithCallback(callback.capture());
      Consumer<ObservableLongMeasurement> collectThreadCount = callback.getValue();
      handler.accept(event(Map.of("activeCount", 10L, "daemonCount", 4L)));
      RecordedEvent next = event(Map.of("activeCount", 15L, "daemonCount", 6L));

      assertThat(collect(collectThreadCount, () -> handler.accept(next))).containsExactly(4L, 6L);
      assertThat(collect(collectThreadCount, () -> {})).containsExactly(6L, 9L);
    }
  }

  @Test
  void g1HeapSummaryRetainsMissingUsageAndUsageFromTheOtherGcPhase() {
    InMemoryMetricReader reader = InMemoryMetricReader.create();
    Set<String> metrics = Set.of(METRIC_NAME_MEMORY, METRIC_NAME_MEMORY_AFTER);
    try (SdkMeterProvider meterProvider =
            SdkMeterProvider.builder().registerMetricReader(reader).build();
        RecordedEventHandler handler =
            G1HeapSummaryHandler.create(meterProvider.get("test"), metrics::contains)) {
      handler.accept(heapEvent(1, "Before GC", 16_777_216, 2_097_152));
      handler.accept(heapEvent(1, "After GC", 0, 3_145_728));

      assertThat(reader.collectAllMetrics())
          .satisfiesExactlyInAnyOrder(
              metric ->
                  assertUsage(
                      assertThat(metric).hasName(METRIC_NAME_MEMORY), 16_777_216, 2_097_152),
              metric ->
                  assertUsage(assertThat(metric).hasName(METRIC_NAME_MEMORY_AFTER), 0, 3_145_728));

      handler.accept(event(Map.of("gcId", 2L, "when", "Before GC", "edenUsedSize", 25_165_824L)));

      assertThat(reader.collectAllMetrics())
          .satisfiesExactlyInAnyOrder(
              metric ->
                  assertUsage(
                      assertThat(metric).hasName(METRIC_NAME_MEMORY), 25_165_824, 2_097_152),
              metric ->
                  assertUsage(assertThat(metric).hasName(METRIC_NAME_MEMORY_AFTER), 0, 3_145_728));
    }
  }

  private static void assertUsage(MetricAssert metric, long eden, long survivor) {
    metric.hasLongSumSatisfying(sum ->
        sum.hasPointsSatisfying(
            point -> point.hasAttributes(ATTR_G1_EDEN_SPACE).hasValue(eden),
            point -> point.hasAttributes(ATTR_G1_SURVIVOR_SPACE).hasValue(survivor)));
  }

  private static List<Long> collect(
      Consumer<ObservableLongMeasurement> callback, Runnable afterFirstRecord) {
    List<Long> values = new ArrayList<>();
    callback.accept(
        new ObservableLongMeasurement() {
          @Override
          public void record(long value) {
            values.add(value);
            if (values.size() == 1) {
              afterFirstRecord.run();
            }
          }

          @Override
          public void record(long value, Attributes attributes) {
            record(value);
          }
        });
    return values;
  }

  private static RecordedEvent heapEvent(long gcId, String when, long eden, long survivor) {
    return event(
        Map.of(
            "gcId", gcId,
            "when", when,
            "edenUsedSize", eden,
            "survivorUsedSize", survivor,
            "edenTotalSize", 33_554_432L));
  }

  private static RecordedEvent event(Map<String, ?> values) {
    return mock(
        RecordedEvent.class,
        invocation ->
            switch (invocation.getMethod().getName()) {
              case "hasField" -> values.containsKey(invocation.getArgument(0));
              case "getLong", "getString" -> values.get(invocation.getArgument(0));
              default -> RETURNS_DEFAULTS.answer(invocation);
            });
  }
}
