/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LoadBenchmarkTest {

  @Test
  void registersPetclinicAndWebfluxWithTheBaselineComparison() {
    for (String id : new String[] {"petclinic", "webflux"}) {
      var workload = LoadBenchmark.get(id);
      assertThat(workload.id()).isEqualTo(id);
      assertThat(workload.variants())
          .extracting(LoadBenchmark.Variant::name)
          .containsExactly("none", "latest", "revision");
      assertThat(workload.variants())
          .extracting(LoadBenchmark.Variant::agent)
          .containsExactly(
              LoadBenchmark.AgentSelection.NONE,
              LoadBenchmark.AgentSelection.LATEST,
              LoadBenchmark.AgentSelection.REVISION);
      assertThat(workload.app().usesPostgres()).isTrue();
      assertThat(workload.loadScript(Path.of(".")).normalize()).isEqualTo(Path.of("k6", "load.js"));
      assertThat(workload.preflightScript(Path.of(".")).normalize())
          .isEqualTo(Path.of("load-benchmarks", id, "preflight.js"));
    }
  }

  @Test
  void customWorkloadCanOverrideVariantsAndUseLocalScripts() {
    LoadBenchmark workload =
        new LoadBenchmark() {
          @Override
          public String id() {
            return "custom";
          }

          @Override
          public String name() {
            return "Custom";
          }

          @Override
          public App app() {
            return new App("custom.jar", 8080, "/", false, Map.of());
          }

          @Override
          public boolean useLocalLoadScript() {
            return true;
          }

          @Override
          public java.util.List<Variant> variants() {
            return java.util.List.of(
                new Variant("custom", AgentSelection.REVISION, Map.of(), Map.of("KEY", "value")));
          }
        };
    assertThat(workload.loadScript(Path.of(".")).normalize())
        .isEqualTo(Path.of("load-benchmarks", "custom", "load.js"));
    assertThat(workload.preflightScript(Path.of(".")).normalize())
        .isEqualTo(Path.of("load-benchmarks", "custom", "preflight.js"));
    assertThat(workload.variants())
        .extracting(LoadBenchmark.Variant::name)
        .containsExactly("custom");
  }

  @Test
  void rejectsUnknownOrInvalidWorkloadIdsBeforeResolvingPaths() {
    assertThatThrownBy(() -> LoadBenchmark.get("../petclinic"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Invalid load benchmark workload");
    assertThatThrownBy(() -> LoadBenchmark.get("unregistered"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Unknown load benchmark workload");
  }

  @Test
  void variantsKeepNamesSeparateFromTheirAgentAndInputs() {
    var control =
        new LoadBenchmark.Variant(
            "control", LoadBenchmark.AgentSelection.REVISION, Map.of(), Map.of());
    var enabled =
        new LoadBenchmark.Variant(
            "enabled",
            LoadBenchmark.AgentSelection.REVISION,
            Map.of("example.enabled", "true"),
            Map.of("EXPECT_ENABLED", "true"));

    assertThat(control.name()).isEqualTo("control");
    assertThat(control.agent()).isEqualTo(LoadBenchmark.AgentSelection.REVISION);
    assertThat(enabled.name()).isEqualTo("enabled");
    assertThat(enabled.agent()).isEqualTo(LoadBenchmark.AgentSelection.REVISION);
    assertThat(enabled.jvmProperties()).containsEntry("example.enabled", "true");
    assertThat(enabled.k6Inputs()).containsEntry("EXPECT_ENABLED", "true");
  }
}
