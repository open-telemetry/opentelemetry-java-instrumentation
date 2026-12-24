/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.util;

import io.opentelemetry.instrumentation.api.semconv.code.CodeAttributesGetter;
import javax.annotation.Nullable;

enum ClassAndMethodAttributesGetter implements CodeAttributesGetter<ClassAndMethod> {
  INSTANCE;

  @Nullable
  @Override
  public Class<?> getCodeClass(ClassAndMethod classAndMethod) {
    return classAndMethod.getDeclaringClass();
  }

  @Nullable
  @Override
  public String getCodeMethodName(ClassAndMethod classAndMethod) {
    return classAndMethod.getMethodName();
  }
}
