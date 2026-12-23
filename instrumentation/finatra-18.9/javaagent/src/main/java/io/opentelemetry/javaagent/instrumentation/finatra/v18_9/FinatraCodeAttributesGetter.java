/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.finatra.v18_9;

import io.opentelemetry.instrumentation.api.semconv.code.CodeAttributesGetter;
import javax.annotation.Nullable;

class FinatraCodeAttributesGetter implements CodeAttributesGetter<FinatraRequest> {
  @Nullable
  @Override
  public Class<?> getCodeClass(FinatraRequest request) {
    return request.declaringClass();
  }

  @Nullable
  @Override
  public String getCodeMethodName(FinatraRequest request) {
    return request.methodName();
  }
}
