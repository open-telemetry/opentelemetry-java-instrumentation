/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.config;

import io.opentelemetry.agents.Agent;
import io.opentelemetry.containers.BenchmarkDependency;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

public interface LoadBenchmark {
  String id();

  String name();

  App app();

  String requestPath();

  default List<Variant> variants() {
    return List.of(
        new Variant("none", AgentSelection.NONE, Map.of()),
        new Variant("latest", AgentSelection.LATEST, Map.of()),
        new Variant("revision", AgentSelection.REVISION, Map.of()));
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
      String jar,
      int port,
      String readyPath,
      List<BenchmarkDependency> dependencies,
      Map<String, String> env) {
    public static Builder builder(String jar) {
      return new Builder(jar);
    }

    public static final class Builder {
      private final String jar;
      private final List<BenchmarkDependency> dependencies = new ArrayList<>();
      private final Map<String, String> env = new HashMap<>();
      private Integer port;
      private String readyPath;

      private Builder(String jar) {
        this.jar = Objects.requireNonNull(jar, "jar");
      }

      public Builder port(int port) {
        this.port = port;
        return this;
      }

      public Builder readyPath(String readyPath) {
        this.readyPath = readyPath;
        return this;
      }

      public Builder dependency(BenchmarkDependency dependency) {
        dependencies.add(dependency);
        return this;
      }

      public Builder env(String name, String value) {
        env.put(name, value);
        return this;
      }

      public App build() {
        if (port == null || readyPath == null) {
          throw new IllegalStateException("App port and readiness path are required");
        }
        return new App(jar, port, readyPath, List.copyOf(dependencies), Map.copyOf(env));
      }
    }
  }

  record Variant(String name, AgentSelection agent, Map<String, String> jvmProperties) {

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
