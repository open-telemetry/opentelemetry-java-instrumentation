/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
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
  void checksTheSharedScript() throws Exception {
    Path script = tempDir.resolve("k6").resolve("load.js");
    assertThatThrownBy(() -> OverheadTests.validateLoadScript(tempDir))
        .hasMessageContaining(script.toString());
    Files.createDirectories(script.getParent());
    Files.createFile(script);
    assertThatCode(() -> OverheadTests.validateLoadScript(tempDir)).doesNotThrowAnyException();
  }
}
