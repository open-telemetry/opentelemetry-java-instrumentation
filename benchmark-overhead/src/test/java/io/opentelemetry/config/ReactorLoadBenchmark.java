/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class ReactorLoadBenchmark implements LoadBenchmark {

  @Override
  public String id() {
    return "webflux-reactor";
  }

  @Override
  public String name() {
    return "WebFlux Reactor propagation comparison";
  }

  @Override
  public App app() {
    return new App(
        "webflux-reactor-benchmark.jar",
        8080,
        "/owners/1",
        true,
        Map.of(
            "SPRING_R2DBC_URL", "r2dbc:postgresql://postgres:5432/petclinic",
            "SPRING_R2DBC_USERNAME", "petclinic",
            "SPRING_R2DBC_PASSWORD", "petclinic"));
  }

  @Override
  public boolean useLocalLoadScript() {
    return true;
  }

  @Override
  public List<Variant> variants() {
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
}
