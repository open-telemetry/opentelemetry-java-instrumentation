/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class ReactorLoadBenchmark {

  static LoadBenchmark create() {
    return new LoadBenchmark(
        "webflux-reactor",
        "WebFlux Reactor propagation comparison",
        new LoadBenchmark.App(
            "webflux-reactor-benchmark.jar",
            8080,
            "/owners/1",
            true,
            Map.of(
                "SPRING_R2DBC_URL", "r2dbc:postgresql://postgres:5432/petclinic",
                "SPRING_R2DBC_USERNAME", "petclinic",
                "SPRING_R2DBC_PASSWORD", "petclinic")),
        variants());
  }

  private static List<LoadBenchmark.Variant> variants() {
    List<LoadBenchmark.Variant> variants = new ArrayList<>();
    for (boolean automatic : new boolean[] {false, true}) {
      for (boolean agent : new boolean[] {false, true}) {
        String name =
            "reactor-" + (agent ? "on" : "off") + "-automatic-" + (automatic ? "on" : "off");
        variants.add(
            new LoadBenchmark.Variant(
                name,
                LoadBenchmark.AgentSelection.REVISION,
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

  private ReactorLoadBenchmark() {}
}
