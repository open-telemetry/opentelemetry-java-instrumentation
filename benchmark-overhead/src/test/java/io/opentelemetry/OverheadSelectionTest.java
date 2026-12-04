/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.config.LoadBenchmark;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OverheadSelectionTest {
  @TempDir Path tempDir;

  @Test
  void selectsExplicitWorkloadsOrNightlyPath() {
    assertThat(OverheadTests.selectWorkload(null, null)).isNull();
    assertThat(OverheadTests.selectWorkload("/agents", "petclinic").id()).isEqualTo("petclinic");
    assertThat(OverheadTests.selectWorkload("/agents", "webflux").id()).isEqualTo("webflux");
  }

  @Test
  void rejectsIncompleteOrInvalidSelection() {
    assertThatThrownBy(() -> OverheadTests.selectWorkload("/agents", null))
        .hasMessageContaining("requires a scenario ID");
    assertThatThrownBy(() -> OverheadTests.selectWorkload(null, "petclinic"))
        .hasMessageContaining("requires an agent directory");
    assertThatThrownBy(() -> OverheadTests.selectWorkload("/agents", "../petclinic"))
        .hasMessageContaining("Invalid load benchmark workload");
    assertThatThrownBy(() -> OverheadTests.selectWorkload("/agents", "unknown"))
        .hasMessageContaining("Unknown load benchmark workload");
  }

  @Test
  void checksTheSelectedDefaultOrLocalScript() throws Exception {
    LoadBenchmark standard = LoadBenchmark.get("petclinic");
    LoadBenchmark custom =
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
            return new App("custom.jar", 8080, "/", false, Map.of());
          }

          @Override
          public boolean useLocalLoadScript() {
            return true;
          }
        };
    Files.createDirectories(tempDir.resolve("k6"));
    Files.createFile(tempDir.resolve("k6/load.js"));
    assertThatCode(() -> OverheadTests.validateLoadScript(standard, tempDir))
        .doesNotThrowAnyException();
    assertThatThrownBy(() -> OverheadTests.validateLoadScript(custom, tempDir))
        .hasMessageContaining("load-benchmarks/custom/load.js");
    Files.createDirectories(tempDir.resolve("load-benchmarks/custom"));
    Files.createFile(tempDir.resolve("load-benchmarks/custom/load.js"));
    assertThatCode(() -> OverheadTests.validateLoadScript(custom, tempDir))
        .doesNotThrowAnyException();
  }
}
