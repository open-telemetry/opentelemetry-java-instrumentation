/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.tooling.muzzle;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.function.Predicate;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class HelperClassPredicateTest {

  @ParameterizedTest(name = "should collect references for {0}")
  @CsvSource({
    "io.opentelemetry.javaagent.instrumentation.some_instrumentation.Advice",
    "io.opentelemetry.instrumentation.LibraryClass",
    "com.example.instrumentation.library.ThirdPartyExternalInstrumentation"
  })
  void shouldCollectReferencesFor(String className) {
    Predicate<String> additionalLibraryPredicate =
        name -> name.startsWith("com.example.instrumentation.library");
    HelperClassPredicate predicate = new HelperClassPredicate(additionalLibraryPredicate);

    assertThat(predicate.isHelperClass(className)).isTrue();
  }

  @ParameterizedTest(name = "should not collect references for {0}")
  @CsvSource({
    "java.util.ArrayList",
    "io.opentelemetry.javaagent.tooling.Constants",
    "io.opentelemetry.instrumentation.api.instrumenter.Instrumenter",
    "io.opentelemetry.javaagent.bootstrap.Java8BytecodeBridge"
  })
  void shouldNotCollectReferencesFor(String className) {
    Predicate<String> alwaysFalsePredicate = name -> false;
    HelperClassPredicate predicate = new HelperClassPredicate(alwaysFalsePredicate);

    assertThat(predicate.isHelperClass(className)).isFalse();
  }
}
