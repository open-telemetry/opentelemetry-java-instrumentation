/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jayway.jsonpath.JsonPath;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.startupcheck.OneShotStartupCheckStrategy;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

class FixedRateLoadTest {
  @TempDir Path tempDir;

  @Test
  void acceptsSuccessfulPreflightChecks() {
    assertThatCode(() ->
            FixedRateLoad.validatePreflight(
                """
                {"metrics":{"checks":{"passes":2,"fails":0,"value":1}}}
                """))
        .doesNotThrowAnyException();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"metrics\":{\"iterations\":{\"count\":1}}}",
        "{\"metrics\":{\"checks\":{\"passes\":3,\"fails\":1}}}"
      })
  void rejectsSilentOrFailingPreflightChecks(String summary) {
    assertThatThrownBy(() -> FixedRateLoad.validatePreflight(summary))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("must pass at least one check and fail none");
  }

  @Test
  void readsK6FullRunValidationAndWindowMeasurements() {
    assertThat(
            FixedRateLoad.read(
                """
                {"metrics":{
                  "load_start_epoch_ms":{"values":{"value":1800000000000}},
                  "http_reqs":{"values":{"count":72000}},
                  "iterations":{"values":{"count":72000}},
                  "checks":{"values":{"passes":72000,"fails":0}},
                  "window_completed":{"values":{"count":71000}},
                  "window_request_duration":{"values":{"p(95)":1.25}}
                }}
                """))
        .isEqualTo(new FixedRateLoad.Phase(1800000000000L, 72000, 72000, 72000, 0, 0, 71000, 1.25));
  }

  @Test
  void reportsLowerWindowCompletionsWithoutFailingFullRunValidation() throws Exception {
    Path output = tempDir.resolve("summary.md");
    var warmup = new FixedRateLoad.Phase(0, 36000, 36000, 36000, 0, 0, 35000, 2.5);
    var clean = new FixedRateLoad.Phase(0, 72000, 72000, 72000, 0, 0, 70000, 2.5);
    FixedRateLoad.writeReport(
        output,
        "WebFlux",
        List.of(
            new FixedRateLoad.Measurement("none", warmup, clean, 1.125),
            new FixedRateLoad.Measurement("latest", warmup, clean, 1.5)));
    assertThat(Files.readString(output))
        .startsWith("### WebFlux load benchmark\n")
        .contains("| none | 600 | 72,000 | 70,000 | 583.333 | 0 | 0 | 2.500 | 1.125 |")
        .contains("| latest | 600 | 72,000 | 70,000 | 583.333 | 0 | 0 | 2.500 | 1.500 |");
  }

  @Test
  void rejectsErrorsFromRequestsOutsideTheMeasurementWindow() throws Exception {
    Path output = tempDir.resolve("summary.md");
    var warmup = new FixedRateLoad.Phase(0, 36000, 36000, 36000, 0, 0, 35000, 2.5);
    var errorsInGracefulStop = new FixedRateLoad.Phase(0, 72000, 72000, 72000, 1, 0, 71000, 2.5);
    assertThatThrownBy(() ->
            FixedRateLoad.writeReport(
                output,
                "Petclinic",
                List.of(
                    new FixedRateLoad.Measurement("latest", warmup, errorsInGracefulStop, 1.5))))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("latest measurement: 72,000 full-run requests")
        .hasMessageContaining("1 errors");
    assertThat(Files.readString(output))
        .contains("| latest | 600 | 72,000 | 71,000 | 591.667 | 1 | 0 | 2.500 | 1.500 |");
  }

  @Test
  void failsWhenK6HasNoWindowMeasurements() {
    assertThatThrownBy(() ->
            FixedRateLoad.read(
                """
                {"metrics":{
                  "load_start_epoch_ms":{"values":{"value":1800000000000}},
                  "http_reqs":{"values":{"count":72000}},
                  "iterations":{"values":{"count":72000}},
                  "checks":{"values":{"passes":72000,"fails":0}}
                }}
                """))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("No valid in-window request measurements");
  }

  @Test
  void k6RecordsOnlyCompletionsInsideTheHalfOpenWindow() throws Exception {
    Path summary = tempDir.resolve("k6-summary.json");
    try (GenericContainer<?> k6 =
        new GenericContainer<>(DockerImageName.parse("grafana/k6"))
            .withCopyFileToContainer(MountableFile.forHostPath("./k6"), "/app/k6")
            .withCopyFileToContainer(MountableFile.forHostPath("./k6-tests"), "/app/k6-tests")
            .withFileSystemBind(tempDir.toAbsolutePath().toString(), "/results")
            .withCreateContainerCmdModifier(cmd -> cmd.withUser("root"))
            .withEnv("K6_TEST_SUMMARY", "/results/k6-summary.json")
            .withCommand("run", "/app/k6-tests/window-filter-test.js")
            .withStartupCheckStrategy(
                new OneShotStartupCheckStrategy().withTimeout(Duration.ofMinutes(2)))) {
      k6.start();
    }
    var json = JsonPath.parse(Files.readString(summary));
    assertThat(((Number) json.read("$.metrics.window_completed.values.count")).longValue())
        .isEqualTo(2);
    assertThat(((Number) json.read("$.metrics.window_request_duration.values.min")).doubleValue())
        .isEqualTo(10);
    assertThat(((Number) json.read("$.metrics.window_request_duration.values.max")).doubleValue())
        .isEqualTo(20);
  }

  @Test
  void usesOnlyProcessCpuBetweenTheK6WindowBoundaries() {
    var samples =
        List.of(
            new ProcessCpu.Sample(1000, 10),
            new ProcessCpu.Sample(2000, 11),
            new ProcessCpu.Sample(3000, 15),
            new ProcessCpu.Sample(4000, 17));
    assertThat(ProcessCpu.averageCores(samples, 1500, 3500)).isEqualTo(2.75);
    assertThatThrownBy(() -> ProcessCpu.averageCores(samples, 1500, 4001))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("No CPU samples bracket k6 timestamp 4001");
  }

  @Test
  void samplesProcessCpuAndWritesCsv() throws Exception {
    Path output = tempDir.resolve("cpu.csv");
    long before = System.currentTimeMillis();
    List<ProcessCpu.Sample> samples =
        ProcessCpu.sampleDuring(ProcessHandle.current().pid(), output, () -> {});
    long after = System.currentTimeMillis();

    assertThat(samples).hasSizeGreaterThanOrEqualTo(2);
    assertThat(samples.get(0).epochMillis()).isBetween(before, after);
    assertThat(samples.getLast().epochMillis()).isBetween(before, after);
    assertThat(samples.get(0).cpuSeconds()).isGreaterThanOrEqualTo(0);
    assertThat(samples.getLast().cpuSeconds()).isGreaterThanOrEqualTo(samples.get(0).cpuSeconds());
    List<String> rows = Files.readAllLines(output);
    assertThat(rows.get(0)).isEqualTo("epoch_ms,process_cpu_seconds");
    assertThat(rows.subList(1, rows.size()))
        .containsExactlyElementsOf(
            samples.stream()
                .map(sample -> sample.epochMillis() + "," + sample.cpuSeconds())
                .toList());
  }
}
