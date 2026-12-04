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
        .env("SPRING_PROFILES_ACTIVE", "postgres,spring-data-jpa")
        .env("SPRING_SQL_INIT_MODE", "never")
        .env("SPRING_JPA_HIBERNATE_DDLAUTO", "none")
        .build();
  }
}
