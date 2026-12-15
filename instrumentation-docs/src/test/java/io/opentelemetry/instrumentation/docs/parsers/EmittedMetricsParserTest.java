/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.docs.parsers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mockStatic;

import io.opentelemetry.instrumentation.docs.internal.EmittedMetrics;
import io.opentelemetry.instrumentation.docs.internal.TelemetryAttribute;
import io.opentelemetry.instrumentation.docs.utils.FileManager;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

class EmittedMetricsParserTest {

  @Test
  void getMetricsFromFilesHandlesEmptyInput(@TempDir Path tempDir) throws IOException {
    Path telemetryDir = Files.createDirectories(tempDir.resolve(".telemetry"));
    Files.writeString(telemetryDir.resolve("metrics-1.yaml"), "when: default\nmetrics_by_scope:\n");

    assertThat(EmittedMetricsParser.getMetricsFromFiles(tempDir, "")).isEmpty();
  }

  @Test
  void getMetricsFromFilesCombinesFilesCorrectly(@TempDir Path tempDir) throws IOException {
    Path telemetryDir = Files.createDirectories(tempDir.resolve(".telemetry"));

    String file1Content =
        """
        when: default
        metrics_by_scope:
          - scope: io.opentelemetry.MetricParserTest
            metrics:
              - name: metric1
                type: counter
        """;

    String file2Content =
        """
        when: default
        metrics_by_scope:
          - scope: io.opentelemetry.MetricParserTest
            metrics:
              - name: metric2
                type: gauge
        """;

    Files.writeString(telemetryDir.resolve("metrics-1.yaml"), file1Content);
    Files.writeString(telemetryDir.resolve("metrics-2.yaml"), file2Content);

    // Create a non-metrics file that should be ignored
    Files.writeString(telemetryDir.resolve("other-file.yaml"), "some content");

    try (MockedStatic<FileManager> fileManagerMock = mockStatic(FileManager.class)) {
      fileManagerMock
          .when(() -> FileManager.readFileToString(telemetryDir.resolve("metrics-1.yaml")))
          .thenReturn(file1Content);
      fileManagerMock
          .when(() -> FileManager.readFileToString(telemetryDir.resolve("metrics-2.yaml")))
          .thenReturn(file2Content);

      Map<String, EmittedMetrics> result = EmittedMetricsParser.getMetricsFromFiles(tempDir, "");

      EmittedMetrics.MetricsByScope metrics =
          result.get("default").getMetricsByScope().stream()
              .filter(scope -> scope.getScope().equals("io.opentelemetry.MetricParserTest"))
              .findFirst()
              .orElseThrow();

      List<String> metricNames =
          metrics.getMetrics().stream().map(EmittedMetrics.Metric::getName).sorted().toList();
      assertThat(metricNames).containsExactly("metric1", "metric2");
    }
  }

  @Test
  void getMetricsFromFilesPreservesWrappedProfileLabel(@TempDir Path tempDir) throws IOException {
    Path telemetryDir = Files.createDirectories(tempDir.resolve(".telemetry"));
    Files.writeString(
        telemetryDir.resolve("metrics-1.yaml"),
        """
        when: "Experimental.setJfrMetrics(builder, IncludeExclude.builder().setIncluded(\\"\\
          jvm.gc.duration\\", \\"jvm.memory.*\\").build())"
        metrics_by_scope:
          - scope: io.opentelemetry.runtime-telemetry
            metrics:
              - name: jvm.gc.duration
                type: HISTOGRAM
        """);

    assertThat(EmittedMetricsParser.getMetricsFromFiles(tempDir, ""))
        .containsOnlyKeys(
            "Experimental.setJfrMetrics(builder, IncludeExclude.builder()"
                + ".setIncluded(\"jvm.gc.duration\", \"jvm.memory.*\").build())");
  }

  @Test
  void getMetricsFromFilesUnionsAttributesForSameMetric(@TempDir Path tempDir) throws IOException {
    Path telemetryDir = Files.createDirectories(tempDir.resolve(".telemetry"));

    String withState =
        """
        when: Java17
        metrics_by_scope:
          - scope: io.opentelemetry.runtime-telemetry
            metrics:
              - name: jvm.thread.count
                type: LONG_SUM
                attributes:
                  - name: jvm.thread.daemon
                    type: BOOLEAN
                  - name: jvm.thread.state
                    type: STRING
        """;

    String withOtherAttribute =
        """
        when: Java17
        metrics_by_scope:
          - scope: io.opentelemetry.runtime-telemetry
            metrics:
              - name: jvm.thread.count
                type: LONG_SUM
                attributes:
                  - name: jvm.thread.daemon
                    type: BOOLEAN
                  - name: jvm.thread.other
                    type: STRING
        """;

    Files.writeString(telemetryDir.resolve("metrics-1.yaml"), withState);
    Files.writeString(telemetryDir.resolve("metrics-2.yaml"), withOtherAttribute);

    Map<String, EmittedMetrics> result = EmittedMetricsParser.getMetricsFromFiles(tempDir, "");

    EmittedMetrics.MetricsByScope metrics =
        result.get("Java17").getMetricsByScope().stream()
            .filter(scope -> scope.getScope().equals("io.opentelemetry.runtime-telemetry"))
            .findFirst()
            .orElseThrow();

    assertThat(metrics.getMetrics()).hasSize(1);
    EmittedMetrics.Metric metric = metrics.getMetrics().get(0);
    assertThat(metric.getName()).isEqualTo("jvm.thread.count");
    assertThat(metric.getAttributes())
        .containsExactlyInAnyOrder(
            new TelemetryAttribute("jvm.thread.daemon", "BOOLEAN"),
            new TelemetryAttribute("jvm.thread.state", "STRING"),
            new TelemetryAttribute("jvm.thread.other", "STRING"));
  }

  @Test
  void getMetricsFromFilesHandlesNonexistentDirectory() {
    Map<String, EmittedMetrics> result =
        EmittedMetricsParser.getMetricsFromFiles(Paths.get("/nonexistent"), "path");
    assertThat(result).isEmpty();
  }
}
