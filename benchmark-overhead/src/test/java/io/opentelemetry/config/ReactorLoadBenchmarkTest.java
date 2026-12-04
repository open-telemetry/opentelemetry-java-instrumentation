/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.config;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.containers.PostgresContainer;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ReactorLoadBenchmarkTest {

  @Test
  void registersWebfluxReactorWithIndependentPropagationSwitches() {
    var workload = LoadBenchmark.get("webflux-reactor");

    assertThat(workload.app())
        .isEqualTo(
            new LoadBenchmark.App(
                "webflux-reactor-benchmark.jar",
                8080,
                "/owners/1",
                List.of(PostgresContainer.Connection.R2DBC),
                Map.of()));
    assertThat(workload.requestPath()).isEqualTo("/reactor/owner");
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
  }
}
