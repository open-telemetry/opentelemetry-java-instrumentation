/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.runtimetelemetry.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;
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
import io.opentelemetry.instrumentation.runtimetelemetry.internal.classes.ClassesLoadedHandler;
import io.opentelemetry.instrumentation.runtimetelemetry.internal.memory.G1HeapSummaryHandler;
import io.opentelemetry.instrumentation.runtimetelemetry.internal.memory.MetaspaceSummaryHandler;
import io.opentelemetry.instrumentation.runtimetelemetry.internal.memory.ParallelHeapSummaryHandler;
import io.opentelemetry.instrumentation.runtimetelemetry.internal.threads.ThreadCountHandler;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Stream;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordedObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.stubbing.Answer;

@ExtendWith(MockitoExtension.class)
class JfrStateSnapshotTest {
  @Mock private Meter meter;
  @Mock private ObservableLongUpDownCounter observable;

  @Mock(answer = Answers.RETURNS_SELF)
  private LongUpDownCounterBuilder builder;

  @Captor private ArgumentCaptor<Consumer<ObservableLongMeasurement>> callback;

  @BeforeEach
  void setUp() {
    when(meter.upDownCounterBuilder(anyString())).thenReturn(builder);
    when(builder.buildWithCallback(any())).thenReturn(observable);
  }

  @Test
  void threadCountUsesOneSnapshotWhenAnEventArrivesBetweenMeasurements() {
    try (RecordedEventHandler handler =
        ThreadCountHandler.create(meter, "jvm.thread.count"::equals)) {
      Consumer<ObservableLongMeasurement> collectThreadCount = registeredCallback();
      handler.accept(event(Map.of("activeCount", 10L, "daemonCount", 4L)));
      RecordedEvent next = event(Map.of("activeCount", 15L, "daemonCount", 6L));

      assertThat(collect(collectThreadCount, () -> handler.accept(next))).containsExactly(4L, 6L);
      assertThat(collect(collectThreadCount, () -> {})).containsExactly(6L, 9L);
    }
  }

  @Test
  @SuppressWarnings("CannotMockMethod") // Mockito's inline mock maker supports final JFR accessors.
  void classCountPublishesOnlyAfterReadingBothCounts() {
    try (RecordedEventHandler handler =
        ClassesLoadedHandler.create(meter, "jvm.class.count"::equals)) {
      Consumer<ObservableLongMeasurement> collectClassCount = registeredCallback();
      handler.accept(event(Map.of("loadedClassCount", 10L, "unloadedClassCount", 4L)));
      RecordedEvent next = mock(RecordedEvent.class);
      when(next.getLong("loadedClassCount")).thenReturn(15L);
      when(next.getLong("unloadedClassCount"))
          .thenAnswer(invocation -> {
            assertThat(collect(collectClassCount, () -> {})).containsExactly(6L);
            return 6L;
          });

      handler.accept(next);

      assertThat(collect(collectClassCount, () -> {})).containsExactly(9L);
    }
  }

  @ParameterizedTest
  @MethodSource("memoryHandlers")
  void collectionKeepsItsSnapshotAcrossAPartialEvent(
      BiFunction<Meter, Predicate<String>, RecordedEventHandler> factory,
      String metricName,
      RecordedEvent initial,
      RecordedEvent partial,
      List<Long> before,
      List<Long> after) {
    try (RecordedEventHandler handler = factory.apply(meter, metricName::equals)) {
      Consumer<ObservableLongMeasurement> collectMemory = registeredCallback();
      handler.accept(initial);

      assertThat(collect(collectMemory, () -> handler.accept(partial)))
          .containsExactlyElementsOf(before);
      assertThat(collect(collectMemory, () -> {})).containsExactlyElementsOf(after);
    }
  }

  private Consumer<ObservableLongMeasurement> registeredCallback() {
    verify(builder).buildWithCallback(callback.capture());
    return callback.getValue();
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

  private static Stream<Arguments> memoryHandlers() {
    return Stream.of(
        memoryHandler(
            "G1: missing eden usage field",
            G1HeapSummaryHandler::create,
            Constants.METRIC_NAME_MEMORY_AFTER,
            heapEvent("After GC", Map.of("edenUsedSize", 10L, "survivorUsedSize", 20L)),
            heapEvent("After GC", Map.of("survivorUsedSize", 30L)),
            List.of(10L, 20L),
            List.of(10L, 30L)),
        memoryHandler(
            "metaspace: missing class space object",
            MetaspaceSummaryHandler::create,
            Constants.METRIC_NAME_MEMORY,
            event(
                Map.of(
                    "classSpace",
                    space(Map.of("used", 10L)),
                    "metaspace",
                    space(Map.of("used", 20L)))),
            event(Map.of("metaspace", space(Map.of("used", 30L)))),
            List.of(10L, 20L),
            List.of(10L, 30L)),
        memoryHandler(
            "Parallel GC: missing usage field in old object space",
            ParallelHeapSummaryHandler::create,
            Constants.METRIC_NAME_MEMORY,
            heapEvent(
                "Before GC",
                Map.of(
                    "edenSpace", space(Map.of("used", 10L)),
                    "fromSpace", space(Map.of("used", 20L)),
                    "oldObjectSpace", space(Map.of("used", 30L)))),
            heapEvent(
                "Before GC",
                Map.of("fromSpace", space(Map.of("used", 40L)), "oldObjectSpace", space(Map.of()))),
            List.of(10L, 20L, 30L),
            List.of(10L, 40L, 30L)));
  }

  private static Arguments memoryHandler(
      String name,
      BiFunction<Meter, Predicate<String>, RecordedEventHandler> factory,
      String metricName,
      RecordedEvent initial,
      RecordedEvent partial,
      List<Long> before,
      List<Long> after) {
    return argumentSet(name, factory, metricName, initial, partial, before, after);
  }

  private static RecordedEvent heapEvent(String when, Map<String, ?> fields) {
    Map<String, Object> values = new HashMap<>(fields);
    values.put("when", when);
    values.put("gcId", 1L);
    return event(values);
  }

  private static RecordedEvent event(Map<String, ?> values) {
    return mock(RecordedEvent.class, fields(values));
  }

  private static RecordedObject space(Map<String, Long> values) {
    return mock(RecordedObject.class, fields(values));
  }

  private static Answer<Object> fields(Map<String, ?> values) {
    return invocation ->
        switch (invocation.getMethod().getName()) {
          case "hasField" -> values.containsKey(invocation.getArgument(0));
          case "getLong", "getString", "getValue" -> values.get(invocation.getArgument(0));
          default -> RETURNS_DEFAULTS.answer(invocation);
        };
  }
}
