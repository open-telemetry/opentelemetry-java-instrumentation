/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.config;

import io.opentelemetry.agents.Agent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public record LoadBenchmark(String id, String name, App app, List<Variant> variants) {

  private static final Map<String, LoadBenchmark> WORKLOADS =
      Map.of(
          "petclinic",
          new LoadBenchmark(
              "petclinic",
              "Petclinic",
              new App(
                  "spring-petclinic-rest.jar",
                  9966,
                  "/petclinic/actuator/health",
                  true,
                  Map.of(
                      "spring_profiles_active", "postgres,spring-data-jpa",
                      "spring_sql_init_mode", "never",
                      "spring_datasource_url", "jdbc:postgresql://postgres:5432/petclinic",
                      "spring_datasource_username", "petclinic",
                      "spring_datasource_password", "petclinic",
                      "spring_jpa_hibernate_ddl-auto", "none")),
              baselineVariants()),
          "webflux",
          new LoadBenchmark(
              "webflux",
              "WebFlux",
              new App(
                  "webflux-benchmark.jar",
                  8080,
                  "/owners/1",
                  true,
                  Map.of(
                      "SPRING_R2DBC_URL", "r2dbc:postgresql://postgres:5432/petclinic",
                      "SPRING_R2DBC_USERNAME", "petclinic",
                      "SPRING_R2DBC_PASSWORD", "petclinic")),
              baselineVariants()),
          "webflux-reactor",
          new LoadBenchmark(
              "webflux-reactor",
              "WebFlux Reactor propagation comparison",
              new App(
                  "webflux-reactor-benchmark.jar",
                  8080,
                  "/owners/1",
                  true,
                  Map.of(
                      "SPRING_R2DBC_URL", "r2dbc:postgresql://postgres:5432/petclinic",
                      "SPRING_R2DBC_USERNAME", "petclinic",
                      "SPRING_R2DBC_PASSWORD", "petclinic")),
              reactorVariants()));

  public LoadBenchmark {
    if (id == null || !id.matches("[a-z][a-z0-9-]*")) {
      throw new IllegalArgumentException("Invalid load benchmark workload: " + id);
    }
  }

  public static LoadBenchmark get(String id) {
    if (id == null || !id.matches("[a-z][a-z0-9-]*")) {
      throw new IllegalArgumentException("Invalid load benchmark workload: " + id);
    }
    LoadBenchmark workload = WORKLOADS.get(id);
    if (workload == null) {
      throw new IllegalArgumentException("Unknown load benchmark workload: " + id);
    }
    return workload;
  }

  public Path loadScript(Path root) {
    return root.resolve("load-benchmarks").resolve(id).resolve("load.js");
  }

  public Path preflightScript(Path root) {
    return root.resolve("load-benchmarks").resolve(id).resolve("preflight.js");
  }

  public Path appJar(Path root) {
    return root.resolve("apps").resolve(id).resolve("build/libs").resolve(app.jar());
  }

  public String baseUrl() {
    return "http://" + id + ":" + app.port();
  }

  private static List<Variant> baselineVariants() {
    return List.of(
        new Variant("none", AgentSelection.NONE, Map.of(), Map.of()),
        new Variant("latest", AgentSelection.LATEST, Map.of(), Map.of()),
        new Variant("revision", AgentSelection.REVISION, Map.of(), Map.of()));
  }

  private static List<Variant> reactorVariants() {
    List<Variant> variants = new ArrayList<>();
    for (boolean automatic : new boolean[] {false, true}) {
      for (boolean agent : new boolean[] {false, true}) {
        String name =
            "reactor-" + (agent ? "on" : "off") + "-automatic-" + (automatic ? "on" : "off");
        variants.add(
            new Variant(
                name,
                AgentSelection.REVISION,
                Map.of(
                    "otel.instrumentation.reactor.enabled", Boolean.toString(agent),
                    "benchmark.reactor.automatic", Boolean.toString(automatic)),
                Map.of(
                    "EXPECT_AGENT_HOOK", Boolean.toString(agent),
                    "EXPECT_AUTOMATIC", Boolean.toString(automatic))));
      }
    }
    return List.copyOf(variants);
  }

  public record App(
      String jar, int port, String readyPath, boolean usesPostgres, Map<String, String> env) {}

  public record Variant(
      String name,
      AgentSelection agent,
      Map<String, String> jvmProperties,
      Map<String, String> k6Inputs) {

    public Agent resolveAgent(Path agentDirectory) {
      return agent.resolve(agentDirectory);
    }
  }

  public enum AgentSelection {
    NONE,
    LATEST,
    REVISION;

    private Agent resolve(Path agentDirectory) {
      if (this == NONE) {
        return Agent.NONE;
      }
      String name = name().toLowerCase(Locale.ROOT);
      String fileName = this == LATEST ? "release-agent.jar" : "revision-agent.jar";
      Path path = agentDirectory.resolve(fileName);
      if (!Files.isRegularFile(path) || !Files.isReadable(path)) {
        throw new IllegalArgumentException("Missing or unreadable load benchmark agent: " + path);
      }
      return new Agent(name, name, path.toUri().toString());
    }
  }
}
