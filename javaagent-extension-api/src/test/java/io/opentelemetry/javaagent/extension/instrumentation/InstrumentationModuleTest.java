/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.extension.instrumentation;

import static java.util.Collections.emptyList;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class InstrumentationModuleTest {

  @Test
  @SuppressWarnings("deprecation")
  void getterAliasesPreserveNamesAndOrder() {
    InstrumentationModule module =
        new InstrumentationModule("example-1.0", "example", "example-1.0") {
          @Override
          public List<TypeInstrumentation> typeInstrumentations() {
            return emptyList();
          }
        };

    assertThat(module.getInstrumentationNames()).containsExactly("example-1.0", "example");
    assertThat(module.getInstrumentationName()).isEqualTo("example-1.0");
    assertThat(module.instrumentationNames()).isSameAs(module.getInstrumentationNames());
    assertThat(module.instrumentationName()).isEqualTo(module.getInstrumentationName());
  }
}
