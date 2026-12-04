/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import io.opentelemetry.config.LoadBenchmark;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.startupcheck.OneShotStartupCheckStrategy;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

final class FixedRateLoad {
  static final Path OUTPUT = Path.of("build/reports/load-benchmark");
  static final int RATE = 600;
  static final int WARMUP_SECONDS = 60;
  static final int MEASUREMENT_SECONDS = 120;

  static void preflight(
      Network network, LoadBenchmark workload, LoadBenchmark.Variant variant, String prefix)
      throws IOException {
    Path script = workload.preflightScript(Path.of("."));
    if (!Files.isRegularFile(script)) {
      return;
    }
    String summary = prefix + "-preflight-summary.json";
    Path summaryPath = OUTPUT.resolve(summary);
    Files.deleteIfExists(summaryPath);
    try (var probe =
        k6(network, workload, variant)
            .withCommand(
                "run",
                "--vus",
                "1",
                "--iterations",
                "1",
                "--summary-export",
                "/results/" + summary,
                scriptPath(workload, "preflight.js"))) {
      probe.start();
      Files.writeString(OUTPUT.resolve(prefix + "-preflight.log"), probe.getLogs());
    }
    validatePreflight(Files.readString(summaryPath));
  }

  static void validatePreflight(String summary) {
    Map<?, ?> metrics = JsonPath.parse(summary).read("$.metrics", Map.class);
    if (metrics.get("checks") instanceof Map<?, ?> checks
        && checks.get("passes") instanceof Number passes
        && passes.longValue() > 0
        && checks.get("fails") instanceof Number fails
        && fails.longValue() == 0) {
      return;
    }
    throw new IllegalStateException(
        "Load benchmark preflight must pass at least one check and fail none");
  }

  static Measurement run(
      GenericContainer<?> app,
      Network network,
      LoadBenchmark workload,
      LoadBenchmark.Variant variant,
      String prefix)
      throws Exception {
    String warmup = prefix + "-warmup";
    try (var k6 = phase(network, workload, variant, warmup, WARMUP_SECONDS)) {
      k6.start();
    }

    List<ProcessCpu.Sample> samples;
    try (var k6 = phase(network, workload, variant, prefix, MEASUREMENT_SECONDS)) {
      samples =
          ProcessCpu.sampleDuring(
              app.getCurrentContainerInfo().getState().getPid(),
              OUTPUT.resolve(prefix + "-cpu.csv"),
              k6::start);
    }
    Phase warmupResult = read(Files.readString(OUTPUT.resolve(warmup + "-k6-summary.json")));
    Phase measured = read(Files.readString(OUTPUT.resolve(prefix + "-k6-summary.json")));
    double cores =
        ProcessCpu.averageCores(
            samples, measured.startMillis(), measured.startMillis() + MEASUREMENT_SECONDS * 1000L);
    return new Measurement(variant.name(), warmupResult, measured, cores);
  }

  private static GenericContainer<?> phase(
      Network network,
      LoadBenchmark workload,
      LoadBenchmark.Variant variant,
      String prefix,
      int seconds) {
    return k6(network, workload, variant)
        .withEnv("BENCHMARK_RATE", Integer.toString(RATE))
        .withEnv("BENCHMARK_SECONDS", Integer.toString(seconds))
        .withEnv("BENCHMARK_SUMMARY", "/results/" + prefix + "-k6-summary.json")
        .withCommand(
            "run",
            "--out",
            "json=/results/" + prefix + "-k6.json.gz",
            "/app/" + workload.loadScript(Path.of(".")).normalize());
  }

  private static GenericContainer<?> k6(
      Network network, LoadBenchmark workload, LoadBenchmark.Variant variant) {
    return new GenericContainer<>(DockerImageName.parse("grafana/k6"))
        .withNetwork(network)
        .withCopyFileToContainer(MountableFile.forHostPath("./k6"), "/app/k6")
        .withCopyFileToContainer(
            MountableFile.forHostPath("./load-benchmarks"), "/app/load-benchmarks")
        .withFileSystemBind(OUTPUT.toAbsolutePath().toString(), "/results")
        .withCreateContainerCmdModifier(cmd -> cmd.withUser("root"))
        .withEnv(variant.k6Inputs())
        .withEnv("BENCHMARK_BASE_URL", workload.baseUrl())
        .withEnv("BENCHMARK_VARIANT", variant.name())
        .withStartupCheckStrategy(
            new OneShotStartupCheckStrategy().withTimeout(Duration.ofMinutes(5)));
  }

  private static String scriptPath(LoadBenchmark workload, String script) {
    return "/app/load-benchmarks/" + workload.id() + "/" + script;
  }

  static void writeReport(Path path, String workload, List<Measurement> measurements)
      throws IOException {
    StringBuilder summary = new StringBuilder("### " + workload + " load benchmark\n\n");
    summary.append(
        "Warmup: "
            + WARMUP_SECONDS
            + " seconds. Measurement: "
            + MEASUREMENT_SECONDS
            + " seconds. Both use the same fixed arrival rate.\n\n");
    summary.append(
        "| Variant | Offered (req/s) | Full-run requests | In-window completions | Window throughput (req/s) | Full-run errors | Full-run dropped | Window request p95 (ms) | Avg. JVM CPU (cores) |\n"
            + "| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |\n");
    List<String> failures = new ArrayList<>();
    for (Measurement measurement : measurements) {
      Phase measured = measurement.measured();
      summary.append(
          String.format(
              Locale.ROOT,
              "| %s | %,d | %,d | %,d | %.3f | %,d | %,d | %.3f | %.3f |%n",
              measurement.variant(),
              RATE,
              measured.requests(),
              measured.windowCompleted(),
              measured.windowCompleted() / (double) MEASUREMENT_SECONDS,
              measured.errors(),
              measured.dropped(),
              measured.p95(),
              measurement.cores()));
      checkPhase(failures, measurement.variant(), "warmup", measurement.warmup(), WARMUP_SECONDS);
      checkPhase(failures, measurement.variant(), "measurement", measured, MEASUREMENT_SECONDS);
    }
    if (!failures.isEmpty()) {
      summary.append("\nFixed arrival rate or response validation failed:\n\n");
      for (String failure : failures) {
        summary.append("- ").append(failure).append('\n');
      }
    }
    Files.writeString(path, summary);
    if (!failures.isEmpty()) {
      throw new IllegalStateException(String.join("; ", failures));
    }
  }

  private static void checkPhase(
      List<String> failures, String variant, String phase, Phase result, int seconds) {
    long expected = (long) RATE * seconds;
    // k6 can schedule one extra iteration at the arrival window boundary.
    if (result.requests() < expected
        || result.requests() > expected + 1
        || result.requests() != result.iterations()
        || result.requests() != result.checked()
        || result.errors() != 0
        || result.dropped() != 0
        || result.windowCompleted() <= 0
        || !Double.isFinite(result.p95())
        || result.p95() < 0) {
      failures.add(
          String.format(
              Locale.ROOT,
              "%s %s: %,d full-run requests (target %,d), %,d iterations, %,d checked, %,d errors, %,d dropped, %,d in-window completions",
              variant,
              phase,
              result.requests(),
              expected,
              result.iterations(),
              result.checked(),
              result.errors(),
              result.dropped(),
              result.windowCompleted()));
    }
  }

  static Phase read(String summary) {
    DocumentContext json = JsonPath.parse(summary);
    Map<String, Object> metrics = json.read("$.metrics", Map.class);
    if (!metrics.containsKey("window_completed")
        || !metrics.containsKey("window_request_duration")) {
      throw new IllegalStateException("No valid in-window request measurements");
    }
    long windowCompleted = metric(json, "window_completed", "count").longValue();
    if (windowCompleted == 0) {
      throw new IllegalStateException("No valid in-window request measurements");
    }
    long errors = metric(json, "checks", "fails").longValue();
    return new Phase(
        metric(json, "load_start_epoch_ms", "value").longValue(),
        metric(json, "http_reqs", "count").longValue(),
        metric(json, "iterations", "count").longValue(),
        metric(json, "checks", "passes").longValue() + errors,
        errors,
        metrics.containsKey("dropped_iterations")
            ? metric(json, "dropped_iterations", "count").longValue()
            : 0,
        windowCompleted,
        metric(json, "window_request_duration", "p(95)").doubleValue());
  }

  private static Number metric(DocumentContext json, String metric, String field) {
    return json.read("$.metrics." + metric + ".values['" + field + "']");
  }

  record Phase(
      long startMillis,
      long requests,
      long iterations,
      long checked,
      long errors,
      long dropped,
      long windowCompleted,
      double p95) {}

  record Measurement(String variant, Phase warmup, Phase measured, double cores) {}

  private FixedRateLoad() {}
}
