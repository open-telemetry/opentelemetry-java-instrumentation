/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.runtimetelemetry.internal;

import static java.util.Collections.nCopies;
import static org.assertj.core.api.Assertions.assertThat;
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
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Stream;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordedObject;
import org.junit.jupiter.api.BeforeEach;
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

  @Mock(answer = Answers.RETURNS_SELF)
  private LongUpDownCounterBuilder builder;

  @Captor private ArgumentCaptor<Consumer<ObservableLongMeasurement>> callback;

  @BeforeEach
  void setUp() {
    when(meter.upDownCounterBuilder(anyString())).thenReturn(builder);
    when(builder.buildWithCallback(any())).thenReturn(mock(ObservableLongUpDownCounter.class));
  }

  @ParameterizedTest
  @MethodSource("handlers")
  void collectionUsesOneSnapshot(
      BiFunction<Meter, Predicate<String>, RecordedEventHandler> factory,
      String metricName,
      BiFunction<Long, Runnable, RecordedEvent> events,
      int pointCount) {
    try (RecordedEventHandler handler = factory.apply(meter, metricName::equals)) {
      verify(builder).buildWithCallback(callback.capture());
      handler.accept(events.apply(10L, () -> {}));

      List<Long> values =
          collect(callback.getValue(), () -> handler.accept(events.apply(20L, () -> {})));

      assertThat(values).containsExactlyElementsOf(nCopies(pointCount, 10L));
      assertThat(collect(callback.getValue(), () -> {}))
          .containsExactlyElementsOf(nCopies(pointCount, 20L));
    }
  }

  @ParameterizedTest
  @MethodSource("handlers")
  void publishesOnlyCompleteEvents(
      BiFunction<Meter, Predicate<String>, RecordedEventHandler> factory,
      String metricName,
      BiFunction<Long, Runnable, RecordedEvent> events,
      int pointCount) {
    try (RecordedEventHandler handler = factory.apply(meter, metricName::equals)) {
      verify(builder).buildWithCallback(callback.capture());
      handler.accept(events.apply(10L, () -> {}));
      AtomicInteger reads = new AtomicInteger();
      List<Long> duringUpdate = new ArrayList<>();

      handler.accept(events.apply(20L, () -> {
        if (reads.incrementAndGet() == 2) {
          duringUpdate.addAll(collect(callback.getValue(), () -> {}));
        }
      }));

      assertThat(duringUpdate).containsExactlyElementsOf(nCopies(pointCount, 10L));
      assertThat(collect(callback.getValue(), () -> {}))
          .containsExactlyElementsOf(nCopies(pointCount, 20L));
    }
  }

  @ParameterizedTest
  @MethodSource("memoryHandlers")
  void missingFieldsRetainPreviousValues(
      BiFunction<Meter, Predicate<String>, RecordedEventHandler> factory,
      String metricName,
      BiFunction<Long, Runnable, RecordedEvent> events,
      int pointCount) {
    try (RecordedEventHandler handler = factory.apply(meter, metricName::equals)) {
      verify(builder).buildWithCallback(callback.capture());
      handler.accept(events.apply(10L, () -> {}));

      handler.accept(event(Map.of("when", "Before GC", "gcId", 1L), () -> {}));
      handler.accept(event(Map.of("when", "After GC", "gcId", 1L), () -> {}));

      assertThat(collect(callback.getValue(), () -> {}))
          .containsExactlyElementsOf(nCopies(pointCount, 10L));
    }
  }

  private static List<Long> collect(
      Consumer<ObservableLongMeasurement> callback, Runnable afterFirstRecord) {
    List<Long> values = new ArrayList<>();
    callback.accept(new ObservableLongMeasurement() {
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

  private static Stream<Arguments> handlers() {
    return Stream.concat(
        Stream.of(
            handler(
                "threads",
                ThreadCountHandler::create,
                "jvm.thread.count",
                (value, beforeRead) ->
                    event(Map.of("activeCount", 2 * value, "daemonCount", value), beforeRead),
                2),
            handler(
                "classes",
                ClassesLoadedHandler::create,
                "jvm.class.count",
                (value, beforeRead) ->
                    event(
                        Map.of("loadedClassCount", 2 * value, "unloadedClassCount", value),
                        beforeRead),
                1)),
        memoryHandlers());
  }

  private static Stream<Arguments> memoryHandlers() {
    return Stream.of(
        handler(
            "G1 usage",
            G1HeapSummaryHandler::create,
            Constants.METRIC_NAME_MEMORY,
            (value, beforeRead) -> g1Event("Before GC", value, beforeRead),
            2),
        handler(
            "G1 after GC",
            G1HeapSummaryHandler::create,
            Constants.METRIC_NAME_MEMORY_AFTER,
            (value, beforeRead) -> g1Event("After GC", value, beforeRead),
            2),
        handler(
            "metaspace usage",
            MetaspaceSummaryHandler::create,
            Constants.METRIC_NAME_MEMORY,
            JfrStateSnapshotTest::metaspaceEvent,
            2),
        handler(
            "metaspace committed",
            MetaspaceSummaryHandler::create,
            Constants.METRIC_NAME_COMMITTED,
            JfrStateSnapshotTest::metaspaceEvent,
            2),
        handler(
            "metaspace limit",
            MetaspaceSummaryHandler::create,
            Constants.METRIC_NAME_MEMORY_LIMIT,
            JfrStateSnapshotTest::metaspaceEvent,
            2),
        handler(
            "parallel usage",
            ParallelHeapSummaryHandler::create,
            Constants.METRIC_NAME_MEMORY,
            (value, beforeRead) -> parallelEvent("Before GC", value, beforeRead),
            3),
        handler(
            "parallel after GC",
            ParallelHeapSummaryHandler::create,
            Constants.METRIC_NAME_MEMORY_AFTER,
            (value, beforeRead) -> parallelEvent("After GC", value, beforeRead),
            3),
        handler(
            "parallel committed",
            ParallelHeapSummaryHandler::create,
            Constants.METRIC_NAME_COMMITTED,
            (value, beforeRead) -> parallelEvent("Before GC", value, beforeRead),
            3),
        handler(
            "parallel limit",
            ParallelHeapSummaryHandler::create,
            Constants.METRIC_NAME_MEMORY_LIMIT,
            (value, beforeRead) -> parallelEvent("Before GC", value, beforeRead),
            3));
  }

  private static Arguments handler(
      String name,
      BiFunction<Meter, Predicate<String>, RecordedEventHandler> factory,
      String metricName,
      BiFunction<Long, Runnable, RecordedEvent> events,
      int pointCount) {
    return Arguments.argumentSet(name, factory, metricName, events, pointCount);
  }

  private static RecordedEvent g1Event(String when, long value, Runnable beforeRead) {
    return event(
        Map.of("when", when, "gcId", 1L, "edenUsedSize", value, "survivorUsedSize", value),
        beforeRead);
  }

  private static RecordedEvent metaspaceEvent(long value, Runnable beforeRead) {
    RecordedObject space =
        mock(
            RecordedObject.class,
            fields(Map.of("used", value, "committed", value, "reserved", value), beforeRead));
    return event(Map.of("classSpace", space, "metaspace", space), beforeRead);
  }

  private static RecordedEvent parallelEvent(String when, long value, Runnable beforeRead) {
    RecordedObject space =
        mock(
            RecordedObject.class,
            fields(
                Map.of("used", value, "size", value, "committedSize", value, "reservedSize", value),
                beforeRead));
    return event(
        Map.of(
            "when", when,
            "gcId", 1L,
            "edenSpace", space,
            "fromSpace", space,
            "oldObjectSpace", space,
            "oldSpace", space,
            "youngSpace", space),
        beforeRead);
  }

  private static RecordedEvent event(Map<String, ?> values, Runnable beforeRead) {
    return mock(RecordedEvent.class, fields(values, beforeRead));
  }

  private static Answer<Object> fields(Map<String, ?> values, Runnable beforeRead) {
    return invocation -> {
      switch (invocation.getMethod().getName()) {
        case "hasField":
          return values.containsKey(invocation.getArgument(0));
        case "getLong":
          beforeRead.run();
          return values.get(invocation.getArgument(0));
        case "getString":
        case "getValue":
          return values.get(invocation.getArgument(0));
        default:
          return RETURNS_DEFAULTS.answer(invocation);
      }
    };
  }
}
