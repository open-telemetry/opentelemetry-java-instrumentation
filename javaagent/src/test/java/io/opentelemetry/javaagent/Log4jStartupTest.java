/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent;

import static java.util.Arrays.asList;
import static java.util.Collections.emptyMap;
import static java.util.Objects.requireNonNull;
import static java.util.stream.Collectors.toList;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@EnabledForJreRange(min = JRE.JAVA_11)
class Log4jStartupTest {
  @ParameterizedTest(name = "withJpl={0}, map={1}, async={2}, inherited={3}")
  @CsvSource({
    "false, DEFAULT, false, false",
    "true, DEFAULT, false, false",
    "true, COPY_ON_WRITE, false, false",
    "true, GARBAGE_FREE, false, false",
    "true, DEFAULT, true, false",
    "true, COPY_ON_WRITE, true, false",
    "true, GARBAGE_FREE, true, false",
    "true, DEFAULT, false, true",
    "true, DEFAULT, true, true"
  })
  void correlatesLogsWhenPrometheusStarts(
      boolean withJpl, MapMode mapMode, boolean async, boolean inheritedInjector) throws Exception {
    String probeClasspath = System.getProperty("log4jStartup.probeClasspath");
    String runtime = System.getProperty("log4jStartup.runtime");
    if (mapMode == MapMode.COPY_ON_WRITE) {
      runtime = System.getProperty("log4jStartup.copyOnWriteRuntime");
    } else if (withJpl) {
      runtime += File.pathSeparator + System.getProperty("log4jStartup.jpl");
    }

    List<String> jvmArgs =
        new ArrayList<>(
            asList(
                "-Dotel.metrics.exporter=prometheus",
                "-Dotel.exporter.prometheus.host=127.0.0.1",
                "-Dotel.exporter.prometheus.port=0",
                "-Dotel.traces.exporter=console",
                "-Dotel.logs.exporter=none",
                "-Dlog4j2.threadContextMap=" + mapMode.setting,
                "-Dlog4j2.configurationFile="
                    + requireNonNull(
                            getClass()
                                .getResource(
                                    async ? "log4j-startup-async.xml" : "log4j-startup.xml"))
                        .toExternalForm()));
    if (inheritedInjector) {
      jvmArgs.add(
          "-Dlog4j2.ContextDataInjector=jvmbootstraptest.Log4jStartupProbe$InheritedContextDataInjector");
    }

    IntegrationTestUtils.ProcessResult result =
        IntegrationTestUtils.runOnSeparateJvmAndCaptureOutput(
            "jvmbootstraptest.Log4jStartupProbe",
            jvmArgs.toArray(new String[0]),
            new String[] {mapMode.className},
            emptyMap(),
            probeClasspath + File.pathSeparator + runtime,
            false);

    String output = result.getOutput();
    assertThat(result.getExitCode()).isZero();
    String[] lines = output.split("\\R");
    List<String> correlations =
        Arrays.stream(lines)
            .filter(line -> line.startsWith("SPAN|"))
            .map(line -> line.substring("SPAN|".length()))
            .collect(toList());
    assertThat(correlations).hasSize(2).doesNotHaveDuplicates();
    String injectorMarker = inheritedInjector ? "|true" : "|";
    List<String> expectedLogs = new ArrayList<>();
    expectedLogs.add(
        "LOG|first span|" + correlations.get(0) + "|application-value" + injectorMarker);
    String[] spanContext = correlations.get(0).split("\\|");
    expectedLogs.add(
        "LOG|inside span with application span ID|"
            + spanContext[0]
            + "|application-span-id|"
            + spanContext[2]
            + "|application-value"
            + injectorMarker);
    expectedLogs.add(
        "LOG|second span|" + correlations.get(1) + "|application-value" + injectorMarker);
    expectedLogs.add("LOG|outside span||||" + injectorMarker);
    assertThat(Arrays.stream(lines).filter(line -> line.startsWith("LOG|")))
        .containsExactlyElementsOf(expectedLogs);
  }

  private enum MapMode {
    DEFAULT("WebApp", "default"),
    COPY_ON_WRITE(
        "org.apache.logging.log4j.spi.CopyOnWriteSortedArrayThreadContextMap",
        "CopyOnWriteSortedArrayThreadContextMap"),
    GARBAGE_FREE("GarbageFree", "GarbageFreeSortedArrayThreadContextMap");

    private final String setting;
    private final String className;

    MapMode(String setting, String className) {
      this.setting = setting;
      this.className = className;
    }
  }
}
