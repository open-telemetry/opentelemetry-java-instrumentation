/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.config;

import io.opentelemetry.agents.Agent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;

public record LoadScenario(String id, String name, App app, List<Variant> variants) {

  public static LoadScenario read(Path root, String id, String agentDirectory) throws IOException {
    Path directory = root.resolve("scenarios").resolve(identifier("scenario", id));
    Properties properties = readProperties(directory.resolve("scenario.properties"));
    requireFile(directory.resolve("load.js"));
    String name = required(properties, "name");
    App app = readApp(root, required(properties, "app"));
    if (agentDirectory.isBlank()) {
      throw new IllegalArgumentException("The load benchmark agent directory must not be blank");
    }

    List<Variant> variants = new ArrayList<>();
    Set<String> names = new HashSet<>();
    boolean defaultMatrix = !properties.containsKey("variants");
    for (String value : properties.getProperty("variants", "none,latest,revision").split(",", -1)) {
      String variant = identifier("variant", value.trim());
      if (!names.add(variant)) {
        throw new IllegalArgumentException("Duplicate load benchmark variant: " + variant);
      }
      String prefix = "variant." + variant + ".";
      String source =
          defaultMatrix
              ? properties.getProperty(prefix + "agent", variant)
              : required(properties, prefix + "agent");
      String probe = properties.getProperty(prefix + "preflight");
      if (probe != null) {
        if (!probe.matches("[a-zA-Z0-9][a-zA-Z0-9._-]*\\.js")) {
          throw new IllegalArgumentException("Invalid preflight script: " + probe);
        }
        requireFile(directory.resolve(probe));
      } else if (Files.isRegularFile(directory.resolve("preflight.js"))) {
        probe = "preflight.js";
      }
      Map<String, String> scriptEnv = entries(properties, prefix + "k6.");
      if (scriptEnv.keySet().stream().anyMatch(key -> key.startsWith("BENCHMARK_"))) {
        throw new IllegalArgumentException("BENCHMARK_ variables are reserved by the k6 runner");
      }
      variants.add(
          new Variant(
              variant,
              resolveAgent(Path.of(agentDirectory), source),
              entries(properties, prefix + "jvm."),
              entries(properties, prefix + "env."),
              scriptEnv,
              probe));
    }
    for (String variant : names) {
      if (names.contains(variant + "-warmup")) {
        throw new IllegalArgumentException(
            "Load benchmark variant collides with warmup artifacts: " + variant + "-warmup");
      }
    }
    return new LoadScenario(id, name, app, List.copyOf(variants));
  }

  public static App readApp(Path root, String id) throws IOException {
    Path directory = root.resolve("apps").resolve(identifier("app", id));
    Properties properties = readProperties(directory.resolve("app.properties"));
    String jar = required(properties, "jar");
    if (!jar.matches("[a-zA-Z0-9][a-zA-Z0-9._-]*\\.jar")) {
      throw new IllegalArgumentException("Invalid application JAR: " + jar);
    }
    Path builtJar = null;
    if (Files.isRegularFile(directory.resolve("settings.gradle.kts"))) {
      builtJar = directory.resolve("build").resolve("libs").resolve(jar);
      requireFile(builtJar);
    }
    int port = Integer.parseInt(required(properties, "port"));
    if (port < 1 || port > 65535) {
      throw new IllegalArgumentException("Invalid application port: " + port);
    }
    String ready = required(properties, "ready");
    if (!ready.startsWith("/") || ready.startsWith("//")) {
      throw new IllegalArgumentException("Expected an application readiness path: " + ready);
    }
    boolean postgres =
        switch (properties.getProperty("dependency", "none")) {
          case "petclinic-postgres" -> true;
          case "none" -> false;
          default ->
              throw new IllegalArgumentException(
                  "Unknown load benchmark dependency in " + directory);
        };
    return new App(
        id,
        properties.getProperty("image"),
        jar,
        builtJar,
        port,
        ready,
        postgres,
        entries(properties, "env."));
  }

  private static Agent resolveAgent(Path agentDir, String source) {
    if (source.equals("none")) {
      return Agent.NONE;
    }
    String filename =
        switch (source) {
          case "latest" -> "release-agent.jar";
          case "revision" -> "revision-agent.jar";
          default -> throw new IllegalArgumentException("Unknown load benchmark agent: " + source);
        };
    Path jar = agentDir.resolve(filename);
    requireFile(jar);
    return new Agent(source, source, jar.toUri().toString());
  }

  private static Properties readProperties(Path path) throws IOException {
    requireFile(path);
    Properties properties = new Properties();
    try (var reader = Files.newBufferedReader(path)) {
      properties.load(reader);
    }
    return properties;
  }

  private static void requireFile(Path path) {
    if (!Files.isRegularFile(path) || !Files.isReadable(path)) {
      throw new IllegalArgumentException("Missing or unreadable load benchmark file: " + path);
    }
  }

  private static String identifier(String kind, String value) {
    if (!value.matches("[a-z][a-z0-9-]*")) {
      throw new IllegalArgumentException("Invalid load benchmark " + kind + ": " + value);
    }
    return value;
  }

  private static String required(Properties properties, String key) {
    String value = properties.getProperty(key);
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("Missing load benchmark setting: " + key);
    }
    return value;
  }

  private static Map<String, String> entries(Properties properties, String prefix) {
    Map<String, String> entries = new TreeMap<>();
    for (String key : properties.stringPropertyNames()) {
      if (key.startsWith(prefix)) {
        entries.put(key.substring(prefix.length()), properties.getProperty(key));
      }
    }
    return Map.copyOf(entries);
  }

  public record App(
      String id,
      String image,
      String jar,
      Path builtJar,
      int port,
      String ready,
      boolean postgres,
      Map<String, String> env) {
    public String baseUrl() {
      return "http://" + id + ":" + port;
    }
  }

  public record Variant(
      String name,
      Agent agent,
      Map<String, String> jvmProperties,
      Map<String, String> appEnv,
      Map<String, String> scriptEnv,
      String preflight) {}
}
