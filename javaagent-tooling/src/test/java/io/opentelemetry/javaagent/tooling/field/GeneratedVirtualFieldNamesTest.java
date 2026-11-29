/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.tooling.field;

import static net.bytebuddy.jar.asm.Type.getType;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class GeneratedVirtualFieldNamesTest {

  private static Stream<Arguments> virtualFieldImplementationCases() {
    return Stream.of(
        argumentSet(
            "unnamed field",
            "",
            "io.opentelemetry.javaagent.bootstrap.field.VirtualFieldImpl$java$lang$Runnable$java$lang$String____"),
        argumentSet(
            "named field",
            "test",
            "io.opentelemetry.javaagent.bootstrap.field.VirtualFieldImpl$test$java$lang$Runnable$java$lang$String____"));
  }

  @ParameterizedTest
  @MethodSource("virtualFieldImplementationCases")
  void virtualFieldImplementation(String fieldName, String expected) {
    assertThat(
            GeneratedVirtualFieldNames.getVirtualFieldImplementationClassName(
                getType(Runnable.class).getClassName(),
                getType(String[][].class).getClassName(),
                fieldName))
        .isEqualTo(expected);
  }

  private static Stream<Arguments> accessorInterfaceCases() {
    return Stream.of(
        argumentSet(
            "unnamed field",
            "",
            "io.opentelemetry.javaagent.bootstrap.field.VirtualFieldAccessor$java$lang$Runnable$java$lang$String__"),
        argumentSet(
            "named field",
            "test",
            "io.opentelemetry.javaagent.bootstrap.field.VirtualFieldAccessor$test$java$lang$Runnable$java$lang$String__"));
  }

  @ParameterizedTest
  @MethodSource("accessorInterfaceCases")
  void accessorInterface(String fieldName, String expected) {
    assertThat(
            GeneratedVirtualFieldNames.getFieldAccessorInterfaceName(
                getType(Runnable.class).getClassName(),
                getType(String[].class).getClassName(),
                fieldName))
        .isEqualTo(expected);
  }

  private static Stream<Arguments> fieldCases() {
    return Stream.of(
        argumentSet(
            "unnamed field",
            "",
            "__opentelemetryVirtualField$java$lang$Runnable$java$lang$String__"),
        argumentSet(
            "named field",
            "test",
            "__opentelemetryVirtualField$test$java$lang$Runnable$java$lang$String__"));
  }

  @ParameterizedTest
  @MethodSource("fieldCases")
  void field(String fieldName, String expected) {
    assertThat(
            GeneratedVirtualFieldNames.getRealFieldName(
                getType(Runnable.class).getClassName(),
                getType(String[].class).getClassName(),
                fieldName))
        .isEqualTo(expected);
  }

  private static Stream<Arguments> setterCases() {
    return Stream.of(
        argumentSet(
            "unnamed field",
            "",
            "__set__opentelemetryVirtualField$java$lang$Runnable$java$lang$String__"),
        argumentSet(
            "named field",
            "test",
            "__set__opentelemetryVirtualField$test$java$lang$Runnable$java$lang$String__"));
  }

  @ParameterizedTest
  @MethodSource("setterCases")
  void setter(String fieldName, String expected) {
    assertThat(
            GeneratedVirtualFieldNames.getRealSetterName(
                getType(Runnable.class).getClassName(),
                getType(String[].class).getClassName(),
                fieldName))
        .isEqualTo(expected);
  }

  private static Stream<Arguments> getterCases() {
    return Stream.of(
        argumentSet(
            "unnamed field",
            "",
            "__get__opentelemetryVirtualField$java$lang$Runnable$java$lang$String__"),
        argumentSet(
            "named field",
            "test",
            "__get__opentelemetryVirtualField$test$java$lang$Runnable$java$lang$String__"));
  }

  @ParameterizedTest
  @MethodSource("getterCases")
  void getter(String fieldName, String expected) {
    assertThat(
            GeneratedVirtualFieldNames.getRealGetterName(
                getType(Runnable.class).getClassName(),
                getType(String[].class).getClassName(),
                fieldName))
        .isEqualTo(expected);
  }
}
