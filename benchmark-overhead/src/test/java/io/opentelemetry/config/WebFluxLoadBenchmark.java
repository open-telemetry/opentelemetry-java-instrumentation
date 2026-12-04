/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.config;

import io.opentelemetry.containers.PostgresContainer;
import java.util.List;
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
        List.of(PostgresContainer.Connection.R2DBC),
        Map.of());
  }
}
