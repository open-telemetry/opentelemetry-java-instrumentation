/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.testing.exporter;

import static io.opentelemetry.javaagent.testing.exporter.AgentTestingCustomizer.metricReader;
import static io.opentelemetry.javaagent.testing.exporter.AgentTestingCustomizer.spanProcessor;
import static java.util.concurrent.TimeUnit.SECONDS;

import java.util.List;

public class AgentTestingExporterFactory {

  private static final OtlpInMemorySpanExporter spanExporter = new OtlpInMemorySpanExporter();
  private static final OtlpInMemoryMetricExporter metricExporter = new OtlpInMemoryMetricExporter();
  private static final OtlpInMemoryLogRecordExporter logExporter =
      new OtlpInMemoryLogRecordExporter();

  static {
    TestExportersUtil.initTestExporters();
  }

  static OtlpInMemorySpanExporter spanExporter() {
    return spanExporter;
  }

  static OtlpInMemoryMetricExporter metricExporter() {
    return metricExporter;
  }

  static OtlpInMemoryLogRecordExporter logExporter() {
    return logExporter;
  }

  public static List<byte[]> getSpanExportRequests() {
    return spanExporter.getCollectedExportRequests();
  }

  public static List<byte[]> getMetricExportRequests() {
    metricReader().forceFlush().join(10, SECONDS);
    return metricExporter.getCollectedExportRequests();
  }

  public static List<byte[]> getLogExportRequests() {
    return logExporter.getCollectedExportRequests();
  }

  public static void reset() {
    // Flush meter provider to remove any lingering measurements
    metricReader().forceFlush().join(10, SECONDS);
    spanExporter.reset();
    metricExporter.reset();
    logExporter.reset();
  }

  public static boolean forceFlushCalled() {
    return spanProcessor().forceFlushCalled;
  }

  private AgentTestingExporterFactory() {}
}
