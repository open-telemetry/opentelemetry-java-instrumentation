/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry;

import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.fail;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import io.opentelemetry.agents.Agent;
import io.opentelemetry.config.Configs;
import io.opentelemetry.config.LoadBenchmark;
import io.opentelemetry.config.TestConfig;
import io.opentelemetry.containers.BenchmarkAppContainer;
import io.opentelemetry.containers.BenchmarkDependency;
import io.opentelemetry.containers.CollectorContainer;
import io.opentelemetry.containers.K6Container;
import io.opentelemetry.containers.PostgresContainer;
import io.opentelemetry.results.AppPerfResults;
import io.opentelemetry.results.MainResultsPersister;
import io.opentelemetry.results.ResultsCollector;
import io.opentelemetry.util.NamingConventions;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.startupcheck.OneShotStartupCheckStrategy;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

class OverheadTests {

  private static final Network NETWORK = Network.newNetwork();
  private static final String AGENT_DIR = System.getProperty("load.benchmark.agentDir");
  private static LoadBenchmark workload;
  private static GenericContainer<?> collector;
  private final NamingConventions namingConventions = new NamingConventions();
  private final Map<String, Long> runDurations = new HashMap<>();

  @BeforeAll
  static void setUp() throws IOException {
    workload = selectWorkload(AGENT_DIR, System.getProperty("load.benchmark.scenario"));
    if (workload != null) {
      validateLoadScript(Path.of("."));
    }
    collector = CollectorContainer.build(NETWORK);
    collector.start();
  }

  static void validateLoadScript(Path root) {
    Path script = root.resolve("k6/load.js");
    if (!Files.isRegularFile(script)) {
      throw new IllegalArgumentException("Missing load benchmark script: " + script);
    }
  }

  static LoadBenchmark selectWorkload(String agentDir, String scenario) {
    if (agentDir == null && scenario == null) {
      return null;
    }
    if (agentDir == null) {
      throw new IllegalArgumentException("A load benchmark scenario requires an agent directory");
    }
    if (scenario == null) {
      throw new IllegalArgumentException("A load benchmark agent directory requires a scenario ID");
    }
    return LoadBenchmark.get(scenario);
  }

  @AfterAll
  static void tearDown() {
    try {
      if (collector != null) {
        collector.close();
      }
    } finally {
      NETWORK.close();
    }
  }

  @TestFactory
  Stream<DynamicTest> runAllTestConfigurations() {
    if (workload != null) {
      return Stream.of(dynamicTest(workload.id(), () -> runFixedRateComparison(workload)));
    }
    return Configs.all().map(config -> dynamicTest(config.getName(), () -> runTestConfig(config)));
  }

  void runTestConfig(TestConfig config) throws IOException {
    runDurations.clear();
    config
        .getAgents()
        .forEach(agent -> {
          try {
            runAppOnce(config, agent);
          } catch (Exception e) {
            fail("Unhandled exception in " + config.getName(), e);
          }
        });
    List<AppPerfResults> results =
        new ResultsCollector(namingConventions.local, runDurations).collect(config);
    new MainResultsPersister(config).write(results);
  }

  private void runFixedRateComparison(LoadBenchmark selected) throws IOException {
    Files.createDirectories(FixedRateLoad.OUTPUT);
    List<FixedRateLoad.Measurement> measurements = new ArrayList<>();
    for (var variant : selected.variants()) {
      Agent agent = variant.resolveAgent(Path.of(AGENT_DIR));
      String prefix = selected.id() + "-" + variant.name();
      try {
        measurements.add(
            measureVariant(
                selected, variant, agent, prefix, selected.app().dependencies().iterator()));
      } catch (Exception e) {
        fail("Could not measure " + selected.id() + " with " + variant.name(), e);
      }
    }
    FixedRateLoad.writeReport(
        FixedRateLoad.OUTPUT.resolve("summary.md"), selected.name(), measurements);
  }

  private FixedRateLoad.Measurement measureVariant(
      LoadBenchmark selected,
      LoadBenchmark.Variant variant,
      Agent agent,
      String prefix,
      Iterator<BenchmarkDependency> dependencies)
      throws Exception {
    if (dependencies.hasNext()) {
      try (var dependency = dependencies.next().build(NETWORK)) {
        dependency.start();
        return measureVariant(selected, variant, agent, prefix, dependencies);
      }
    }

    var fixture =
        new BenchmarkAppContainer(
            NETWORK,
            collector,
            agent,
            namingConventions,
            "load-benchmark",
            FixedRateLoad.OUTPUT.toAbsolutePath().toString());
    try (var app = fixture.build(selected, variant.jvmProperties())) {
      app.start();
      FixedRateLoad.preflight(NETWORK, selected, prefix);
      String output = namingConventions.containerResults() + "/" + prefix + ".jfr";
      try (var recording = captureRecording(app, selected.id(), output)) {
        return FixedRateLoad.run(app, NETWORK, selected, variant, prefix);
      }
    }
  }

  void runAppOnce(TestConfig config, Agent agent) throws Exception {
    try (GenericContainer<?> postgres = new PostgresContainer(NETWORK).build()) {
      postgres.start();

      try (GenericContainer<?> petclinic =
          new BenchmarkAppContainer(
                  NETWORK,
                  collector,
                  agent,
                  namingConventions,
                  "petclinic-otel-overhead",
                  namingConventions.localResults())
              .build(LoadBenchmark.get("petclinic"), Map.of())) {
        long start = System.currentTimeMillis();
        petclinic.start();
        writeStartupTimeFile(agent, start);

        if (config.getWarmupSeconds() > 0) {
          doWarmupPhase(config, petclinic);
        }

        long testStart = System.currentTimeMillis();
        startRecording(petclinic, "petclinic", namingConventions.container.jfrFile(agent));

        try (GenericContainer<?> k6 =
            new K6Container(NETWORK, agent, config, namingConventions).build()) {
          k6.start();
          runDurations.put(agent.getName(), System.currentTimeMillis() - testStart);

          // Shut down the JVM gracefully so it writes the JFR recording.
          var result = petclinic.execInContainer("kill", "1");
          if (result.getExitCode() != 0) {
            throw new IllegalStateException("Could not stop Petclinic: " + result);
          }
          while (petclinic.isRunning()) {
            MILLISECONDS.sleep(500);
          }
        }
      }
    }
  }

  private static AutoCloseable captureRecording(
      GenericContainer<?> app, String name, String outFile) throws Exception {
    startRecording(app, name, outFile);
    return () -> {
      var result =
          app.execInContainer("jcmd", "1", "JFR.stop", "name=" + name, "filename=" + outFile);
      if (result.getExitCode() != 0) {
        throw new IllegalStateException("Could not save JFR: " + result);
      }
    };
  }

  private static void startRecording(GenericContainer<?> app, String name, String outFile)
      throws Exception {
    String[] command = {
      "jcmd",
      "1",
      "JFR.start",
      "settings=/app/overhead.jfc",
      "dumponexit=true",
      "name=" + name,
      "filename=" + outFile
    };
    var result = app.execInContainer(command);
    if (result.getExitCode() != 0) {
      throw new IllegalStateException("Could not start JFR: " + result);
    }
  }

  private void doWarmupPhase(TestConfig testConfig, GenericContainer<?> petclinic)
      throws IOException, InterruptedException {
    System.out.println(
        "Performing startup warming phase for " + testConfig.getWarmupSeconds() + " seconds...");

    // excluding the JFR recording from the warmup causes strange inconsistencies in the results
    System.out.println("Starting disposable JFR warmup recording...");
    String[] startCommand = {
      "jcmd",
      "1",
      "JFR.start",
      "settings=/app/overhead.jfc",
      "dumponexit=true",
      "name=warmup",
      "filename=warmup.jfr"
    };
    var startResult = petclinic.execInContainer(startCommand);
    if (startResult.getExitCode() != 0) {
      throw new IllegalStateException("Could not start warmup JFR: " + startResult);
    }

    long deadline = System.currentTimeMillis() + SECONDS.toMillis(testConfig.getWarmupSeconds());
    while (System.currentTimeMillis() < deadline) {
      try (GenericContainer<?> k6 =
          new GenericContainer<>(DockerImageName.parse("grafana/k6"))
              .withNetwork(NETWORK)
              .withCopyFileToContainer(MountableFile.forHostPath("./k6"), "/app")
              .withCommand("run", "-u", "5", "-i", "200", "/app/basic.js")
              .withStartupCheckStrategy(
                  new OneShotStartupCheckStrategy().withTimeout(Duration.ofMinutes(5)))) {
        k6.start();
      }
    }

    System.out.println("Stopping disposable JFR warmup recording...");
    String[] stopCommand = {"jcmd", "1", "JFR.stop", "name=warmup"};
    var stopResult = petclinic.execInContainer(stopCommand);
    if (stopResult.getExitCode() != 0) {
      throw new IllegalStateException("Could not stop warmup JFR: " + stopResult);
    }

    System.out.println("Warmup complete.");
  }

  private void writeStartupTimeFile(Agent agent, long start) throws IOException {
    long delta = System.currentTimeMillis() - start;
    Path startupPath = Path.of(namingConventions.local.startupDurationFile(agent));
    Files.writeString(startupPath, String.valueOf(delta));
  }
}
