/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.config;

import io.opentelemetry.containers.PostgresContainer;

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
    return App.builder("spring-petclinic-rest.jar")
        .port(9966)
        .readyPath("/petclinic/actuator/health")
        .dependency(PostgresContainer.Connection.JDBC)
        .env("spring_profiles_active", "postgres,spring-data-jpa")
        .env("spring_sql_init_mode", "never")
        .env("spring_jpa_hibernate_ddl-auto", "none")
        .build();
  }
}
