/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.runtimetelemetry.internal.memory;

import static io.opentelemetry.instrumentation.runtimetelemetry.internal.memory.JfrFields.getLongOrPrevious;
import static io.opentelemetry.instrumentation.runtimetelemetry.internal.memory.JfrFields.getRecordedObject;
import static io.opentelemetry.semconv.JvmAttributes.JVM_MEMORY_POOL_NAME;
import static io.opentelemetry.semconv.JvmAttributes.JVM_MEMORY_TYPE;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.metrics.Meter;
import io.opentelemetry.instrumentation.runtimetelemetry.internal.Constants;
import io.opentelemetry.instrumentation.runtimetelemetry.internal.RecordedEventHandler;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordedObject;

/**
 * This class handles GCHeapConfiguration JFR events.
 *
 * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
 * at any time.
 */
public final class MetaspaceSummaryHandler implements RecordedEventHandler {
  private static final String EVENT_NAME = "jdk.MetaspaceSummary";

  private static final Attributes ATTR_MEMORY_METASPACE =
      Attributes.of(JVM_MEMORY_TYPE, Constants.NON_HEAP, JVM_MEMORY_POOL_NAME, "Metaspace");
  private static final Attributes ATTR_MEMORY_COMPRESSED_CLASS_SPACE =
      Attributes.of(
          JVM_MEMORY_TYPE, Constants.NON_HEAP, JVM_MEMORY_POOL_NAME, "Compressed Class Space");

  private final List<AutoCloseable> observables = new ArrayList<>();
  private final Set<String> metricNames;

  // Only the recording stream updates the snapshot.
  private volatile Snapshot snapshot = new Snapshot(0, 0, 0, 0, 0, 0);

  @Nullable
  public static MetaspaceSummaryHandler create(Meter meter, Predicate<String> metricNamePredicate) {
    Set<String> metricNames =
        RecordedEventHandler.selectMetricNames(
            metricNamePredicate,
            Constants.METRIC_NAME_MEMORY,
            Constants.METRIC_NAME_COMMITTED,
            Constants.METRIC_NAME_MEMORY_LIMIT);
    return metricNames.isEmpty() ? null : new MetaspaceSummaryHandler(meter, metricNames);
  }

  private MetaspaceSummaryHandler(Meter meter, Set<String> metricNames) {
    this.metricNames = metricNames;
    if (metricNames.contains(Constants.METRIC_NAME_MEMORY)) {
      observables.add(
          meter
              .upDownCounterBuilder(Constants.METRIC_NAME_MEMORY)
              .setDescription(Constants.METRIC_DESCRIPTION_MEMORY)
              .setUnit(Constants.BYTES)
              .buildWithCallback(measurement -> {
                Snapshot current = snapshot;
                measurement.record(current.classUsage, ATTR_MEMORY_COMPRESSED_CLASS_SPACE);
                measurement.record(current.totalUsage, ATTR_MEMORY_METASPACE);
              }));
    }
    if (metricNames.contains(Constants.METRIC_NAME_COMMITTED)) {
      observables.add(
          meter
              .upDownCounterBuilder(Constants.METRIC_NAME_COMMITTED)
              .setDescription(Constants.METRIC_DESCRIPTION_COMMITTED)
              .setUnit(Constants.BYTES)
              .buildWithCallback(measurement -> {
                Snapshot current = snapshot;
                measurement.record(current.classCommitted, ATTR_MEMORY_COMPRESSED_CLASS_SPACE);
                measurement.record(current.totalCommitted, ATTR_MEMORY_METASPACE);
              }));
    }
    if (metricNames.contains(Constants.METRIC_NAME_MEMORY_LIMIT)) {
      observables.add(
          meter
              .upDownCounterBuilder(Constants.METRIC_NAME_MEMORY_LIMIT)
              .setDescription(Constants.METRIC_DESCRIPTION_MEMORY_LIMIT)
              .setUnit(Constants.BYTES)
              .buildWithCallback(measurement -> {
                Snapshot current = snapshot;
                measurement.record(current.classLimit, ATTR_MEMORY_COMPRESSED_CLASS_SPACE);
                measurement.record(current.totalLimit, ATTR_MEMORY_METASPACE);
              }));
    }
  }

  @Override
  public String getEventName() {
    return EVENT_NAME;
  }

  @Override
  public Set<String> getMetricNames() {
    return metricNames;
  }

  @Override
  public void accept(RecordedEvent event) {
    Snapshot previous = snapshot;
    RecordedObject classSpace = getRecordedObject(event, "classSpace");
    RecordedObject metaspace = getRecordedObject(event, "metaspace");
    snapshot =
        new Snapshot(
            getLongOrPrevious(classSpace, Constants.USED, previous.classUsage),
            getLongOrPrevious(classSpace, Constants.COMMITTED, previous.classCommitted),
            getLongOrPrevious(metaspace, Constants.USED, previous.totalUsage),
            getLongOrPrevious(metaspace, Constants.COMMITTED, previous.totalCommitted),
            getLongOrPrevious(classSpace, Constants.RESERVED, previous.classLimit),
            getLongOrPrevious(metaspace, Constants.RESERVED, previous.totalLimit));
  }

  @Override
  public void close() {
    RecordedEventHandler.closeObservables(observables);
  }

  private record Snapshot(
      long classUsage,
      long classCommitted,
      long totalUsage,
      long totalCommitted,
      long classLimit,
      long totalLimit) {}
}
