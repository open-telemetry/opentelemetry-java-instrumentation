/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.config;

import io.opentelemetry.containers.PostgresContainer;
import java.util.List;
import java.util.Map;

final class PetclinicLoadBenchmark implements LoadBenchmark {
  @Override
  public String id() {
    return "petclinic";
  }

  @Override
  public String name() {
    return "Petclinic";
  }

  @Override
  public String requestPath() {
    return "/petclinic/api/owners/1";
  }

  @Override
  public App app() {
    return new App(
        "spring-petclinic-rest.jar",
        9966,
        "/petclinic/actuator/health",
        List.of(PostgresContainer.Connection.JDBC),
        Map.of(
            "spring_profiles_active", "postgres,spring-data-jpa",
            "spring_sql_init_mode", "never",
            "spring_jpa_hibernate_ddl-auto", "none"));
  }
}
