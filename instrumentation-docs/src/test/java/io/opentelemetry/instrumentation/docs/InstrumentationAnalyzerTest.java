/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.docs;

import static java.util.Arrays.asList;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.instrumentation.docs.internal.EmittedMetrics;
import io.opentelemetry.instrumentation.docs.internal.InstrumentationModule;
import io.opentelemetry.instrumentation.docs.internal.InstrumentationType;
import io.opentelemetry.instrumentation.docs.parsers.ModuleParser;
import io.opentelemetry.instrumentation.docs.utils.FileManager;
import io.opentelemetry.instrumentation.docs.utils.InstrumentationPath;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@SuppressWarnings("NullAway")
class InstrumentationAnalyzerTest {

  @Test
  void testConvertToInstrumentationModule() {
    List<InstrumentationPath> paths =
        asList(
            new InstrumentationPath(
                "log4j-appender-2.17",
                "instrumentation/log4j/log4j-appender-2.17",
                "log4j",
                "log4j",
                InstrumentationType.LIBRARY),
            new InstrumentationPath(
                "log4j-appender-2.17",
                "instrumentation/log4j/log4j-appender-2.17",
                "log4j",
                "log4j",
                InstrumentationType.JAVAAGENT),
            new InstrumentationPath(
                "spring-web",
                "instrumentation/spring/spring-web",
                "spring",
                "spring",
                InstrumentationType.LIBRARY));

    List<InstrumentationModule> modules = ModuleParser.convertToModules(paths);

    assertThat(modules).hasSize(2);

    InstrumentationModule log4jModule =
        modules.stream()
            .filter(e -> e.getInstrumentationName().equals("log4j-appender-2.17"))
            .findFirst()
            .orElse(null);

    assertThat(log4jModule).isNotNull();
    assertThat(log4jModule.getNamespace()).isEqualTo("log4j");
    assertThat(log4jModule.getGroup()).isEqualTo("log4j");
    assertThat(log4jModule.getSrcPath()).isEqualTo("instrumentation/log4j/log4j-appender-2.17");
    assertThat(log4jModule.getScopeInfo().getName())
        .isEqualTo("io.opentelemetry.log4j-appender-2.17");

    InstrumentationModule springModule =
        modules.stream()
            .filter(e -> e.getInstrumentationName().equals("spring-web"))
            .findFirst()
            .orElse(null);

    assertThat(springModule).isNotNull();
    assertThat(springModule.getNamespace()).isEqualTo("spring");
    assertThat(springModule.getGroup()).isEqualTo("spring");
    assertThat(springModule.getSrcPath()).isEqualTo("instrumentation/spring/spring-web");
    assertThat(springModule.getScopeInfo().getName()).isEqualTo("io.opentelemetry.spring-web");
  }

  @Test
  void testModuleConverterCreatesUniqueModules() {
    List<InstrumentationPath> paths =
        asList(
            new InstrumentationPath(
                "same-name",
                "instrumentation/test1/same-name",
                "namespace1",
                "group1",
                InstrumentationType.LIBRARY),
            new InstrumentationPath(
                "same-name",
                "instrumentation/test2/same-name",
                "namespace2",
                "group2",
                InstrumentationType.LIBRARY));

    List<InstrumentationModule> modules = ModuleParser.convertToModules(paths);

    // Should create 2 separate modules because they have different group/namespace combinations
    assertThat(modules).hasSize(2);

    assertThat(
            modules.stream()
                .anyMatch(
                    m -> m.getGroup().equals("group1") && m.getNamespace().equals("namespace1")))
        .isTrue();
    assertThat(
            modules.stream()
                .anyMatch(
                    m -> m.getGroup().equals("group2") && m.getNamespace().equals("namespace2")))
        .isTrue();
  }

  @ParameterizedTest
  @CsvSource({"oshi-5.0, oshi, false", "oshi-5.0, oshi-5.0.1, true"})
  void testAnalyzeAppliesEmittedScopeBeforeFilteringTelemetry(
      String moduleName, String emittedName, boolean overrideScope, @TempDir Path tempDir)
      throws IOException {
    String scopeName = "io.opentelemetry." + emittedName;
    Path instrumentationDir = tempDir.resolve("instrumentation").resolve(moduleName);
    Path javaagentDir = Files.createDirectories(instrumentationDir.resolve("javaagent"));
    if (overrideScope) {
      Files.writeString(
          javaagentDir.resolve("gradle.properties"),
          "otel.instrumentation.scope.name=" + scopeName);
    }
    Path telemetryDir = instrumentationDir.resolve(".telemetry");
    Files.createDirectories(telemetryDir);

    Files.writeString(
        telemetryDir.resolve("scope-abc123.yaml"),
        """
        scopes:
          - name: io.opentelemetry.sdk.metrics
            version: null
            schemaUrl: null
          - name: %s
            version: 2.14.0
            schemaUrl: null
        """
            .formatted(scopeName));
    Files.writeString(
        telemetryDir.resolve("metrics-abc123.yaml"),
        """
        when: default
        metrics_by_scope:
        - scope: %s
          metrics:
          - name: system.memory.usage
            description: System memory usage
            type: LONG_SUM
            unit: By
            attributes:
            - name: state
              type: STRING
            is_monotonic: false
        """
            .formatted(scopeName));

    List<InstrumentationModule> modules =
        new InstrumentationAnalyzer(new FileManager(tempDir)).analyze();

    assertThat(modules).hasSize(1);
    InstrumentationModule module = modules.get(0);
    assertThat(module.getInstrumentationName()).isEqualTo(moduleName);
    assertThat(module.getScopeInfo().getName()).isEqualTo(scopeName);
    assertThat(module.getMetrics()).containsOnlyKeys("default");
    assertThat(module.getMetrics().get("default"))
        .extracting(EmittedMetrics.Metric::getName)
        .containsExactly("system.memory.usage");
  }
}
