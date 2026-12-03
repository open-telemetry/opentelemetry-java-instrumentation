/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LoadScenarioTest {
  @TempDir Path directory;

  private Path scenario;
  private Path app;

  @BeforeEach
  void setUp() throws Exception {
    scenario = Files.createDirectories(directory.resolve("scenarios/branch-experiment"));
    app = Files.createDirectories(directory.resolve("apps/example-app"));
    Files.writeString(
        scenario.resolve("scenario.properties"), "name=Experiment\napp=example-app\n");
    Files.createFile(scenario.resolve("load.js"));
    Files.writeString(
        app.resolve("app.properties"),
        """
        port=8081
        ready=/health
        jar=example.jar
        env.CONFIG=default
        """);
    Files.createFile(directory.resolve("revision-agent.jar"));
  }

  @Test
  void defaultsToComparingNoAgentLatestReleaseAndRevision() throws Exception {
    assertThatThrownBy(() -> read("branch-experiment")).hasMessageContaining("release-agent.jar");
    Files.createFile(directory.resolve("release-agent.jar"));

    var config = read("branch-experiment");
    assertThat(config.variants())
        .extracting(LoadScenario.Variant::name)
        .containsExactly("none", "latest", "revision");
    assertThat(config.app().baseUrl()).isEqualTo("http://example-app:8081");
    assertThat(config.app().postgres()).isFalse();
  }

  @Test
  void loadsTheSelectedAppsJarAndRevisionOnlyVariants() throws Exception {
    Files.createFile(app.resolve("settings.gradle.kts"));
    Path libs = Files.createDirectories(app.resolve("build/libs"));
    Files.writeString(
        scenario.resolve("scenario.properties"),
        """
        name=Experiment
        app=example-app
        variants=baseline,custom
        variant.baseline.agent=revision
        variant.custom.agent=revision
        variant.custom.jvm.example.enabled=true
        variant.custom.env.CONFIG=custom
        variant.custom.k6.EXPECTED=present
        variant.custom.preflight=custom-check.js
        """);
    Files.createFile(scenario.resolve("preflight.js"));
    Files.createFile(scenario.resolve("custom-check.js"));

    assertThatThrownBy(() -> read("branch-experiment")).hasMessageContaining("example.jar");
    Path jar = Files.createFile(libs.resolve("example.jar"));

    var config = read("branch-experiment");
    assertThat(config.app().builtJar()).isEqualTo(jar);
    assertThat(config.app().env()).containsExactlyEntriesOf(Map.of("CONFIG", "default"));
    assertThat(config.variants())
        .extracting(LoadScenario.Variant::name)
        .containsExactly("baseline", "custom");
    assertThat(config.variants().getFirst().preflight()).isEqualTo("preflight.js");
    var custom = config.variants().getLast();
    assertThat(custom.agent().getUrl())
        .isEqualTo(directory.resolve("revision-agent.jar").toUri().toURL());
    assertThat(custom.jvmProperties()).containsExactlyEntriesOf(Map.of("example.enabled", "true"));
    assertThat(custom.appEnv()).containsExactlyEntriesOf(Map.of("CONFIG", "custom"));
    assertThat(custom.scriptEnv()).containsExactlyEntriesOf(Map.of("EXPECTED", "present"));
    assertThat(custom.preflight()).isEqualTo("custom-check.js");
  }

  @Test
  void rejectsInvalidSelectionsAndMissingScripts() throws Exception {
    assertThatThrownBy(() -> read("../branch-experiment"))
        .hasMessageContaining("Invalid load benchmark scenario");
    assertThatThrownBy(() -> read("not-registered"))
        .hasMessageContaining("not-registered")
        .hasMessageContaining("scenario.properties");
    Files.delete(scenario.resolve("load.js"));
    assertThatThrownBy(() -> read("branch-experiment")).hasMessageContaining("load.js");
  }

  @Test
  void rejectsDuplicateVariantsThatWouldOverwriteEachOthersArtifacts() throws Exception {
    Files.writeString(
        scenario.resolve("scenario.properties"),
        """
        name=Experiment
        app=example-app
        variants=baseline,baseline
        variant.baseline.agent=revision
        """);
    assertThatThrownBy(() -> read("branch-experiment"))
        .hasMessageContaining("Duplicate load benchmark variant: baseline");
  }

  @Test
  void rejectsVariantsThatWouldOverwriteWarmupArtifacts() throws Exception {
    Files.writeString(
        scenario.resolve("scenario.properties"),
        """
        name=Experiment
        app=example-app
        variants=baseline,baseline-warmup
        variant.baseline.agent=revision
        variant.baseline-warmup.agent=revision
        """);
    assertThatThrownBy(() -> read("branch-experiment"))
        .hasMessageContaining("collides with warmup artifacts: baseline-warmup");
  }

  private LoadScenario read(String id) throws Exception {
    return LoadScenario.read(directory, id, directory.toString());
  }
}
