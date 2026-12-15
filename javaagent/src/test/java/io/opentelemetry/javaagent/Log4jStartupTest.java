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
import java.util.regex.Pattern;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@EnabledForJreRange(min = JRE.JAVA_11)
class Log4jStartupTest {
  @ParameterizedTest(name = "withJpl={0}, map={1}, delivery={2}, inherited={3}")
  @CsvSource({
    "false, DEFAULT, SYNC, false",
    "false, DEFAULT, SYNC_MODULE_PATH, false",
    "true, DEFAULT, SYNC, false",
    "true, COPY_ON_WRITE, SYNC, false",
    "true, GARBAGE_FREE, SYNC, false",
    "true, DEFAULT, ASYNC_APPENDER, false",
    "true, COPY_ON_WRITE, ASYNC_APPENDER, false",
    "true, GARBAGE_FREE, ASYNC_APPENDER, false",
    "true, DEFAULT, SYNC, true",
    "true, DEFAULT, ASYNC_LOGGER, false",
    "true, DEFAULT, ASYNC_LOGGER_WITHOUT_THREAD_LOCALS, true",
    "true, DEFAULT, CUSTOM_FACTORY, false",
    "false, DEFAULT, CUSTOM_FACTORY_WITH_CUSTOM_INJECTOR, false",
    "false, DEFAULT, SYNC, true"
  })
  void correlatesLogsWhenPrometheusStarts(
      boolean withJpl, MapMode mapMode, Delivery delivery, boolean inheritedInjector)
      throws Exception {
    String probeClasspath = System.getProperty("log4jStartup.probeClasspath");
    String runtime = System.getProperty("log4jStartup.runtime");
    if (mapMode == MapMode.COPY_ON_WRITE) {
      runtime = System.getProperty("log4jStartup.copyOnWriteRuntime");
    } else if (withJpl) {
      runtime += File.pathSeparator + System.getProperty("log4jStartup.jpl");
    }

    // The inherited injector without JPL exercises a parent with only the Log4j API.
    boolean splitLoaders = inheritedInjector && !withJpl;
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
                                    delivery == Delivery.ASYNC_APPENDER
                                        ? "log4j-startup-async.xml"
                                        : "log4j-startup.xml"))
                        .toExternalForm()));
    if (delivery == Delivery.ASYNC_LOGGER
        || delivery == Delivery.ASYNC_LOGGER_WITHOUT_THREAD_LOCALS) {
      jvmArgs.add(
          "-Dlog4j2.contextSelector=org.apache.logging.log4j.core.async.AsyncLoggerContextSelector");
    }
    if (delivery == Delivery.ASYNC_LOGGER_WITHOUT_THREAD_LOCALS) {
      jvmArgs.add("-Dlog4jStartup.disableAsyncThreadLocals=true");
    }
    if (delivery == Delivery.CUSTOM_FACTORY
        || delivery == Delivery.CUSTOM_FACTORY_WITH_CUSTOM_INJECTOR) {
      jvmArgs.add("-Dlog4jStartup.customFactory=true");
    }
    if (delivery == Delivery.CUSTOM_FACTORY_WITH_CUSTOM_INJECTOR) {
      jvmArgs.add(
          "-Dlog4j2.ContextDataInjector=jvmbootstraptest.Log4jStartupProbe$ProviderAwareContextDataInjector");
    }
    if (inheritedInjector) {
      jvmArgs.add(
          "-Dlog4j2.ContextDataInjector=jvmbootstraptest.Log4jStartupProbe$InheritedContextDataInjector");
    }
    String[] probeArgs = {mapMode.className};
    if (splitLoaders || delivery == Delivery.SYNC_MODULE_PATH) {
      List<String> jars = new ArrayList<>(asList(runtime.split(Pattern.quote(File.pathSeparator))));
      String coreJar = removeJar(jars, "log4j-core-");
      if (splitLoaders) {
        // The API's fallback provider initializes before Core is visible.
        jvmArgs.add("-Dorg.apache.logging.log4j.simplelog.showContextMap=true");
        probeArgs = new String[] {mapMode.className, coreJar};
      } else {
        String apiJar = removeJar(jars, "log4j-api-");
        jvmArgs.add("--module-path=" + coreJar + File.pathSeparator + apiJar);
        jvmArgs.add("--add-modules=org.apache.logging.log4j.core");
      }
      runtime = String.join(File.pathSeparator, jars);
    }

    IntegrationTestUtils.ProcessResult result =
        IntegrationTestUtils.runOnSeparateJvmAndCaptureOutput(
            "jvmbootstraptest.Log4jStartupProbe",
            jvmArgs.toArray(new String[0]),
            probeArgs,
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
    String injectorMarker = inheritedInjector ? "|" + !splitLoaders : "|";
    List<String> expectedLogs = new ArrayList<>();
    expectedLogs.add(
        "LOG|first span|" + correlations.get(0) + "|application-value" + injectorMarker);
    expectedLogs.add(
        "LOG|inside span with application span ID|"
            + correlations.get(0)
            + "|application-value"
            + injectorMarker);
    expectedLogs.add(
        "LOG|second span|" + correlations.get(1) + "|application-value" + injectorMarker);
    expectedLogs.add("LOG|outside span||||" + injectorMarker);
    assertThat(Arrays.stream(lines).filter(line -> line.startsWith("LOG|")))
        .containsExactlyElementsOf(expectedLogs);
  }

  private static String removeJar(List<String> jars, String prefix) {
    String jar =
        jars.stream()
            .filter(path -> new File(path).getName().startsWith(prefix))
            .findFirst()
            .orElseThrow(IllegalStateException::new);
    jars.remove(jar);
    return jar;
  }

  private enum Delivery {
    SYNC,
    SYNC_MODULE_PATH,
    ASYNC_APPENDER,
    ASYNC_LOGGER,
    ASYNC_LOGGER_WITHOUT_THREAD_LOCALS,
    CUSTOM_FACTORY,
    CUSTOM_FACTORY_WITH_CUSTOM_INJECTOR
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
