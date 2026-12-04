/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.config;

import java.util.Map;

final class WebFluxLoadBenchmark implements LoadBenchmark {
  @Override
  public String id() {
    return "webflux";
  }

  @Override
  public String name() {
    return "WebFlux";
  }

  @Override
  public String requestPath() {
    return "/owners/1";
  }

  @Override
  public App app() {
    return new App(
        "webflux-benchmark.jar",
        8080,
        "/owners/1",
        true,
        Map.of(
            "SPRING_R2DBC_URL", "r2dbc:postgresql://postgres:5432/petclinic",
            "SPRING_R2DBC_USERNAME", "petclinic",
            "SPRING_R2DBC_PASSWORD", "petclinic"));
  }
}
