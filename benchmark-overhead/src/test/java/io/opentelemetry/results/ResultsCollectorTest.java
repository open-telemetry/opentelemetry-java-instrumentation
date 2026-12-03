/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.results;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class ResultsCollectorTest {
  @Test
  void rejectsIncompleteK6Runs() {
    ResultsCollector.verifyIterations(
        "{\"metrics\":{\"iterations\":{\"count\":5000}}}", 5000, "none");
    assertThatThrownBy(() ->
            ResultsCollector.verifyIterations(
                "{\"metrics\":{\"iterations\":{\"count\":4999}}}", 5000, "revision"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("revision completed 4999.0 of 5000 k6 iterations");
  }
}
