/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.tooling.muzzle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import java.util.function.Predicate;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class HelperClassPredicateTest {

  @ParameterizedTest
  @MethodSource("helperClasses")
  void shouldCollectReferencesFor(String className) {
    Predicate<String> additionalLibraryPredicate =
        name -> name.startsWith("com.example.instrumentation.library");
    HelperClassPredicate predicate = new HelperClassPredicate(additionalLibraryPredicate);

    assertThat(predicate.isHelperClass(className)).isTrue();
  }

  private static Stream<Arguments> helperClasses() {
    return Stream.of(
        argumentSet(
            "javaagent instrumentation class",
            "io.opentelemetry.javaagent.instrumentation.some_instrumentation.Advice"),
        argumentSet(
            "library instrumentation class", "io.opentelemetry.instrumentation.LibraryClass"),
        argumentSet(
            "annotation outside the support package",
            "io.opentelemetry.instrumentation.annotations.WithSpan"),
        argumentSet(
            "third-party class accepted by the additional predicate",
            "com.example.instrumentation.library.ThirdPartyExternalInstrumentation"));
  }

  @ParameterizedTest
  @MethodSource("nonHelperClasses")
  void shouldNotCollectReferencesFor(String className) {
    Predicate<String> alwaysFalsePredicate = name -> false;
    HelperClassPredicate predicate = new HelperClassPredicate(alwaysFalsePredicate);

    assertThat(predicate.isHelperClass(className)).isFalse();
  }

  private static Stream<Arguments> nonHelperClasses() {
    return Stream.of(
        argumentSet("JDK class", "java.util.ArrayList"),
        argumentSet("javaagent-tooling class", "io.opentelemetry.javaagent.tooling.Constants"),
        argumentSet(
            "instrumentation-api class",
            "io.opentelemetry.instrumentation.api.instrumenter.Instrumenter"),
        argumentSet("bootstrap class", "io.opentelemetry.javaagent.bootstrap.Java8BytecodeBridge"));
  }

  @ParameterizedTest
  @MethodSource("annotationSupportClasses")
  void shouldTreatAnnotationSupportAsBootstrapClasses(String className) {
    HelperClassPredicate predicate = new HelperClassPredicate(name -> false);

    assertThat(predicate.isHelperClass(className)).isFalse();
    assertThat(predicate.isLibraryClass(className)).isFalse();
  }

  private static Stream<Arguments> annotationSupportClasses() {
    return Stream.of(
        argumentSet(
            "annotation support class",
            "io.opentelemetry.instrumentation.annotations.support.MethodSpanAttributesExtractor"),
        argumentSet(
            "async annotation support class",
            "io.opentelemetry.instrumentation.annotations.support.async.AsyncOperationEndSupport"));
  }
}
