/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent;

import static java.util.Collections.emptyMap;
import static java.util.Objects.requireNonNull;
import static java.util.stream.Collectors.toList;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@EnabledForJreRange(min = JRE.JAVA_11)
class Log4jStartupTest {
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void correlatesEventsWhenLog4jInitializesBeforeMain(boolean threadLocals) throws Exception {
    String classpath =
        String.join(
            File.pathSeparator,
            System.getProperty("log4jStartup.probeClasspath"),
            System.getProperty("log4jStartup.runtime"),
            System.getProperty("log4jStartup.jpl"));
    IntegrationTestUtils.ProcessResult result =
        IntegrationTestUtils.runOnSeparateJvmAndCaptureOutput(
            "jvmbootstraptest.Log4jStartupProbe",
            new String[] {
              "-Xlog:class+init=info",
              "-Dotel.metrics.exporter=prometheus",
              "-Dotel.exporter.prometheus.host=127.0.0.1",
              "-Dotel.exporter.prometheus.port=0",
              "-Dotel.traces.exporter=console",
              "-Dotel.logs.exporter=none",
              "-Dlog4j2.enable.threadlocals=" + threadLocals,
              "-Dlog4j2.garbagefreeThreadContextMap=" + threadLocals,
              "-Dlog4j2.configurationFile="
                  + requireNonNull(getClass().getResource("log4j-startup.xml")).toExternalForm()
            },
            new String[0],
            emptyMap(),
            classpath,
            false);

    assertThat(result.getExitCode()).isZero();
    String output = result.getOutput();
    String injector =
        threadLocals ? "ForGarbageFreeThreadContextMap" : "ForDefaultThreadContextMap";
    int injectorInitialization =
        output.indexOf(
            "Initializing 'org/apache/logging/log4j/core/impl/ThreadContextDataInjector$"
                + injector
                + "'");
    int probeInitialization = output.indexOf("Initializing 'jvmbootstraptest/Log4jStartupProbe'");
    assertThat(injectorInitialization).isNotNegative().isLessThan(probeInitialization);
    String[] lines = output.split("\\R");
    List<String> expected =
        Arrays.stream(lines)
            .filter(line -> line.startsWith("EXPECTED|"))
            .map(line -> "LOG|" + line.substring("EXPECTED|".length()))
            .collect(toList());
    assertThat(expected).hasSize(2);
    expected.add("LOG|outside span||||");
    assertThat(Arrays.stream(lines).filter(line -> line.startsWith("LOG|")))
        .containsExactlyElementsOf(expected);
  }
}
