/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.containers.PostgresContainer;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LoadBenchmarkTest {

  @Test
  void registersPetclinicAndWebfluxWithTheBaselineComparison() {
    for (String id : new String[] {"petclinic", "webflux"}) {
      var workload = LoadBenchmark.get(id);
      assertThat(workload.id()).isEqualTo(id);
      assertThat(workload.variants())
          .extracting(LoadBenchmark.Variant::name)
          .containsExactly("none", "latest", "revision");
      assertThat(workload.variants())
          .extracting(LoadBenchmark.Variant::agent)
          .containsExactly(
              LoadBenchmark.AgentSelection.NONE,
              LoadBenchmark.AgentSelection.LATEST,
              LoadBenchmark.AgentSelection.REVISION);
    }
    assertThat(LoadBenchmark.get("petclinic").app().dependencies())
        .containsExactly(PostgresContainer.Connection.JDBC);
    assertThat(LoadBenchmark.get("webflux").app().dependencies())
        .containsExactly(PostgresContainer.Connection.R2DBC);
    assertThat(LoadBenchmark.get("petclinic").app())
        .isEqualTo(
            new LoadBenchmark.App(
                "spring-petclinic-rest.jar",
                9966,
                "/petclinic/actuator/health",
                List.of(PostgresContainer.Connection.JDBC),
                Map.of(
                    "spring_profiles_active", "postgres,spring-data-jpa",
                    "spring_sql_init_mode", "never",
                    "spring_jpa_hibernate_ddl-auto", "none")));
    assertThat(LoadBenchmark.get("webflux").app())
        .isEqualTo(
            new LoadBenchmark.App(
                "webflux-benchmark.jar",
                8080,
                "/owners/1",
                List.of(PostgresContainer.Connection.R2DBC),
                Map.of()));
    assertThat(LoadBenchmark.get("petclinic").requestPath()).isEqualTo("/petclinic/api/owners/1");
    assertThat(LoadBenchmark.get("petclinic").app().readyPath())
        .isEqualTo("/petclinic/actuator/health");
    assertThat(LoadBenchmark.get("webflux").requestPath()).isEqualTo("/owners/1");
    assertThat(LoadBenchmark.get("webflux").app().readyPath()).isEqualTo("/owners/1");
  }

  @Test
  void customWorkloadCanOverrideVariants() {
    LoadBenchmark workload =
        new LoadBenchmark() {
          @Override
          public String id() {
            return "custom";
          }

          @Override
          public String name() {
            return "Custom";
          }

          @Override
          public App app() {
            return App.builder("custom.jar").port(8080).readyPath("/").build();
          }

          @Override
          public String requestPath() {
            return "/owners/1";
          }

          @Override
          public java.util.List<Variant> variants() {
            return java.util.List.of(new Variant("custom", AgentSelection.REVISION, Map.of()));
          }
        };
    assertThat(workload.variants())
        .extracting(LoadBenchmark.Variant::name)
        .containsExactly("custom");
    assertThat(workload.app().dependencies()).isEmpty();
    assertThat(workload.app().env()).isEmpty();
  }

  @Test
  void appBuilderRequiresLaunchSettings() {
    assertThatThrownBy(() -> LoadBenchmark.App.builder(null))
        .isInstanceOf(NullPointerException.class)
        .hasMessageContaining("jar");
    assertThatThrownBy(() -> LoadBenchmark.App.builder("app.jar").readyPath("/").build())
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("port");
    assertThatThrownBy(() -> LoadBenchmark.App.builder("app.jar").port(8080).build())
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("readiness path");
  }

  @Test
  void appBuilderCreatesImmutableSnapshots() {
    var builder =
        LoadBenchmark.App.builder("app.jar")
            .port(8080)
            .readyPath("/")
            .dependency(PostgresContainer.Connection.JDBC)
            .env("key", "value");
    var app = builder.build();
    builder.dependency(PostgresContainer.Connection.R2DBC).env("key", "changed");

    assertThat(app.dependencies()).containsExactly(PostgresContainer.Connection.JDBC);
    assertThat(app.env()).containsExactlyEntriesOf(Map.of("key", "value"));
    assertThatThrownBy(() -> app.dependencies().clear())
        .isInstanceOf(UnsupportedOperationException.class);
    assertThatThrownBy(() -> app.env().clear()).isInstanceOf(UnsupportedOperationException.class);
  }

  @Test
  void rejectsUnknownOrInvalidWorkloadIdsBeforeResolvingPaths() {
    assertThatThrownBy(() -> LoadBenchmark.get("../petclinic"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Invalid load benchmark workload");
    assertThatThrownBy(() -> LoadBenchmark.get("unregistered"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Unknown load benchmark workload");
  }

  @Test
  void variantsKeepNamesSeparateFromTheirAgentAndProperties() {
    var control =
        new LoadBenchmark.Variant("control", LoadBenchmark.AgentSelection.REVISION, Map.of());
    var enabled =
        new LoadBenchmark.Variant(
            "enabled", LoadBenchmark.AgentSelection.REVISION, Map.of("example.enabled", "true"));

    assertThat(control.name()).isEqualTo("control");
    assertThat(control.agent()).isEqualTo(LoadBenchmark.AgentSelection.REVISION);
    assertThat(enabled.name()).isEqualTo("enabled");
    assertThat(enabled.agent()).isEqualTo(LoadBenchmark.AgentSelection.REVISION);
    assertThat(enabled.jvmProperties()).containsEntry("example.enabled", "true");
  }
}
