/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.logback.appender.v1_0.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class AttributeSelectorsTest {

  @Test
  void splitsCommaSeparatedValues() {
    assertThat(AttributeSelectors.split(null)).isEmpty();
    assertThat(AttributeSelectors.split("")).isEmpty();
    assertThat(AttributeSelectors.split(" , ")).isEmpty();
    assertThat(AttributeSelectors.split("key1, key2 ,,key3"))
        .containsExactly("key1", "key2", "key3");
  }
}
