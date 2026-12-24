/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.util;

import com.google.auto.value.AutoValue;
import io.opentelemetry.instrumentation.api.semconv.code.CodeAttributesGetter;

@AutoValue
public abstract class ClassAndMethod {

  public static CodeAttributesGetter<ClassAndMethod> codeAttributesGetter() {
    return ClassAndMethodAttributesGetter.INSTANCE;
  }

  public static ClassAndMethod create(Class<?> declaringClass, String methodName) {
    return new AutoValue_ClassAndMethod(declaringClass, methodName);
  }

  public Class<?> getDeclaringClass() {
    // Keep dispatching to the original property for existing subclasses.
    return declaringClass();
  }

  public String getMethodName() {
    return methodName();
  }

  /**
   * @deprecated Use {@link #getDeclaringClass()} instead. May be removed in the next minor release.
   */
  @Deprecated
  public abstract Class<?> declaringClass();

  /**
   * @deprecated Use {@link #getMethodName()} instead. May be removed in the next minor release.
   */
  @Deprecated
  public abstract String methodName();
}
