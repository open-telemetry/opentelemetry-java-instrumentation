/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.internal;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class ConfiguredResourceAttributesHolderTest {

  @Test
  void resourceAttributesAreUnmodifiable() {
    assertThatThrownBy(
            () -> ConfiguredResourceAttributesHolder.getResourceAttributes().put("key", "value"))
        .isInstanceOf(UnsupportedOperationException.class);
  }
}
