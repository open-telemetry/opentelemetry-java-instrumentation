/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.config;

import io.opentelemetry.containers.PostgresContainer;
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
    return App.builder("webflux-reactor-benchmark.jar")
        .port(8080)
        .readyPath("/owners/1")
        .dependency(PostgresContainer.Connection.R2DBC)
        .build();
  }

  @Override
  public String requestPath() {
    return "/reactor/owner";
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
                    "benchmark.reactor.automatic", Boolean.toString(automatic))));
      }
    }
    return List.copyOf(variants);
  }
}
