/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.testing.junit.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

@ResourceLock("test.expectedInstrumentationScopeName")
class HttpServerTestOptionsTest {
  private static final String PROPERTY = "test.expectedInstrumentationScopeName";
  private final String previousValue = System.getProperty(PROPERTY);

  @AfterEach
  void restoreProperty() {
    if (previousValue == null) {
      System.clearProperty(PROPERTY);
    } else {
      System.setProperty(PROPERTY, previousValue);
    }
  }

  @Test
  void optInUsesProperty() {
    System.setProperty(PROPERTY, "io.opentelemetry.example");
    HttpServerTestOptions options =
        new HttpServerTestOptions().useModuleInstrumentationName(span -> false);
    assertThat(options.expectedInstrumentationScopeName).isEqualTo("io.opentelemetry.example");
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"  ", "\t"})
  void optInRequiresNonBlankProperty(String value) {
    if (value == null) {
      System.clearProperty(PROPERTY);
    } else {
      System.setProperty(PROPERTY, value);
    }
    assertThatThrownBy(
            () -> new HttpServerTestOptions().useModuleInstrumentationName(span -> false))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining(PROPERTY);
  }

  @Test
  void defaultDoesNotRequireProperty() {
    System.clearProperty(PROPERTY);
    assertThat(new HttpServerTestOptions().expectedInstrumentationScopeName).isNull();
  }
}
