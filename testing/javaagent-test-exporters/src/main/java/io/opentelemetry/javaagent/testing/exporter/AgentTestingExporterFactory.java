/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.testing.exporter;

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

  static OtlpInMemorySpanExporter getSpanExporter() {
    return spanExporter;
  }

  static OtlpInMemoryMetricExporter getMetricExporter() {
    return metricExporter;
  }

  static OtlpInMemoryLogRecordExporter getLogExporter() {
    return logExporter;
  }

  public static List<byte[]> getSpanExportRequests() {
    return spanExporter.getCollectedExportRequests();
  }

  public static List<byte[]> getMetricExportRequests() {
    AgentTestingCustomizer.getMetricReader().forceFlush().join(10, SECONDS);
    return metricExporter.getCollectedExportRequests();
  }

  public static List<byte[]> getLogExportRequests() {
    return logExporter.getCollectedExportRequests();
  }

  public static void reset() {
    // Flush meter provider to remove any lingering measurements
    AgentTestingCustomizer.getMetricReader().forceFlush().join(10, SECONDS);
    spanExporter.reset();
    metricExporter.reset();
    logExporter.reset();
  }

  public static boolean forceFlushCalled() {
    return AgentTestingCustomizer.getSpanProcessor().forceFlushCalled;
  }

  private AgentTestingExporterFactory() {}
}
