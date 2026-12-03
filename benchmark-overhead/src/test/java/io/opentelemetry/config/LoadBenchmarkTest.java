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
      assertThat(workload.loadScript(Path.of(".")).normalize())
          .isEqualTo(Path.of("load-benchmarks", id, "load.js"));
      assertThat(workload.preflightScript(Path.of(".")).normalize())
          .isEqualTo(Path.of("load-benchmarks", id, "preflight.js"));
    }
  }

  @Test
  void registersWebfluxReactorWithIndependentPropagationSwitches() {
    var workload = LoadBenchmark.get("webflux-reactor");

    assertThat(workload.app())
        .isEqualTo(
            new LoadBenchmark.App(
                "webflux-reactor-benchmark.jar",
                8080,
                "/owners/1",
                true,
                Map.of(
                    "SPRING_R2DBC_URL", "r2dbc:postgresql://postgres:5432/petclinic",
                    "SPRING_R2DBC_USERNAME", "petclinic",
                    "SPRING_R2DBC_PASSWORD", "petclinic")));
    assertThat(workload.variants())
        .extracting(LoadBenchmark.Variant::name)
        .containsExactly(
            "reactor-off-automatic-off",
            "reactor-on-automatic-off",
            "reactor-off-automatic-on",
            "reactor-on-automatic-on");
    assertThat(workload.variants())
        .extracting(LoadBenchmark.Variant::agent)
        .containsExactly(
            LoadBenchmark.AgentSelection.REVISION,
            LoadBenchmark.AgentSelection.REVISION,
            LoadBenchmark.AgentSelection.REVISION,
            LoadBenchmark.AgentSelection.REVISION);
    assertThat(workload.variants())
        .extracting(LoadBenchmark.Variant::jvmProperties)
        .containsExactly(
            Map.of(
                "otel.instrumentation.reactor.enabled", "false",
                "benchmark.reactor.automatic", "false"),
            Map.of(
                "otel.instrumentation.reactor.enabled", "true",
                "benchmark.reactor.automatic", "false"),
            Map.of(
                "otel.instrumentation.reactor.enabled", "false",
                "benchmark.reactor.automatic", "true"),
            Map.of(
                "otel.instrumentation.reactor.enabled", "true",
                "benchmark.reactor.automatic", "true"));
    assertThat(workload.variants())
        .extracting(LoadBenchmark.Variant::k6Inputs)
        .containsExactly(
            Map.of("EXPECT_AGENT_HOOK", "false", "EXPECT_AUTOMATIC", "false"),
            Map.of("EXPECT_AGENT_HOOK", "true", "EXPECT_AUTOMATIC", "false"),
            Map.of("EXPECT_AGENT_HOOK", "false", "EXPECT_AUTOMATIC", "true"),
            Map.of("EXPECT_AGENT_HOOK", "true", "EXPECT_AUTOMATIC", "true"));
    assertThat(workload.loadScript(Path.of(".")).normalize())
        .isEqualTo(Path.of("load-benchmarks", "webflux-reactor", "load.js"));
    assertThat(workload.preflightScript(Path.of(".")).normalize())
        .isEqualTo(Path.of("load-benchmarks", "webflux-reactor", "preflight.js"));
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
