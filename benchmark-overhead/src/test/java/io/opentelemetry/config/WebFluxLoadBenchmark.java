/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.config;

import io.opentelemetry.containers.PostgresContainer;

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
    return App.builder("webflux-benchmark.jar")
        .port(8080)
        .readyPath("/owners/1")
        .dependency(PostgresContainer.Connection.R2DBC)
        .build();
  }
}
