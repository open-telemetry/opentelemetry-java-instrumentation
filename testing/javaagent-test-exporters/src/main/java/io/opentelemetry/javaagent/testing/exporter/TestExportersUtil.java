/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.testing.exporter;

import static io.opentelemetry.javaagent.testing.exporter.AgentTestingExporterFactory.logExporter;
import static io.opentelemetry.javaagent.testing.exporter.AgentTestingExporterFactory.metricExporter;
import static io.opentelemetry.javaagent.testing.exporter.AgentTestingExporterFactory.spanExporter;

import io.opentelemetry.javaagent.testing.provider.AgentTestLogRecordExporterComponentProvider;
import io.opentelemetry.javaagent.testing.provider.AgentTestMetricExporterComponentProvider;
import io.opentelemetry.javaagent.testing.provider.AgentTestSpanExporterComponentProvider;

public class TestExportersUtil {
  public static void initTestExporters() {
    AgentTestSpanExporterComponentProvider.setSpanExporter(spanExporter());
    AgentTestMetricExporterComponentProvider.setMetricExporter(metricExporter());
    AgentTestLogRecordExporterComponentProvider.setLogRecordExporter(logExporter());
  }

  private TestExportersUtil() {}
}
