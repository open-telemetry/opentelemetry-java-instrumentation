/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.util;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.instrumentation.api.semconv.code.CodeAttributesGetter;
import org.junit.jupiter.api.Test;

class ClassAndMethodTest {

  @Test
  @SuppressWarnings("deprecation")
  void generatedValueSupportsBothGetterNames() {
    ClassAndMethod value = ClassAndMethod.create(ClassAndMethodTest.class, "testMethod");

    assertThat(value.getDeclaringClass()).isEqualTo(ClassAndMethodTest.class);
    assertThat(value.getMethodName()).isEqualTo("testMethod");
    assertThat(value.declaringClass()).isEqualTo(value.getDeclaringClass());
    assertThat(value.methodName()).isEqualTo(value.getMethodName());
  }

  @Test
  @SuppressWarnings("deprecation")
  void gettersAndAttributesPreserveExistingOverrides() {
    ClassAndMethod value =
        new ClassAndMethod() {
          @Override
          public Class<?> declaringClass() {
            return ClassAndMethodTest.class;
          }

          @Override
          public String methodName() {
            return "overriddenMethod";
          }
        };

    assertThat(value.getDeclaringClass()).isEqualTo(ClassAndMethodTest.class);
    assertThat(value.getMethodName()).isEqualTo("overriddenMethod");
    CodeAttributesGetter<ClassAndMethod> getter = ClassAndMethod.codeAttributesGetter();
    assertThat(getter.getCodeClass(value)).isEqualTo(ClassAndMethodTest.class);
    assertThat(getter.getCodeMethodName(value)).isEqualTo("overriddenMethod");
  }
}
