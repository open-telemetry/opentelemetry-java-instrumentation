/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.config;

import io.opentelemetry.agents.Agent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public interface LoadBenchmark {
  String id();

  String name();

  App app();

  default List<Variant> variants() {
    return List.of(
        new Variant("none", AgentSelection.NONE, Map.of(), Map.of()),
        new Variant("latest", AgentSelection.LATEST, Map.of(), Map.of()),
        new Variant("revision", AgentSelection.REVISION, Map.of(), Map.of()));
  }

  default boolean useLocalLoadScript() {
    return false;
  }

  default Path loadScript(Path root) {
    return useLocalLoadScript()
        ? workloadDirectory(root).resolve("load.js")
        : root.resolve("k6").resolve("load.js");
  }

  default Path preflightScript(Path root) {
    return workloadDirectory(root).resolve("preflight.js");
  }

  private Path workloadDirectory(Path root) {
    LoadBenchmarkRegistry.validateId(id());
    return root.resolve("load-benchmarks").resolve(id());
  }

  default Path appJar(Path root) {
    LoadBenchmarkRegistry.validateId(id());
    return root.resolve("apps").resolve(id()).resolve("build/libs").resolve(app().jar());
  }

  default String baseUrl() {
    return "http://" + id() + ":" + app().port();
  }

  static LoadBenchmark get(String id) {
    return LoadBenchmarkRegistry.get(id);
  }

  record App(
      String jar, int port, String readyPath, boolean usesPostgres, Map<String, String> env) {}

  record Variant(
      String name,
      AgentSelection agent,
      Map<String, String> jvmProperties,
      Map<String, String> k6Inputs) {

    public Agent resolveAgent(Path agentDirectory) {
      return agent.resolve(agentDirectory);
    }
  }

  enum AgentSelection {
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
