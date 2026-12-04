/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class OverheadSelectionTest {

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
}
