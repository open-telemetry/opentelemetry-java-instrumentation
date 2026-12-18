/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.boot.autoconfigure.internal.instrumentation.annotations;

import io.opentelemetry.instrumentation.api.semconv.code.CodeAttributesGetter;

final class JoinPointCodeAttributesExtractor implements CodeAttributesGetter<JoinPointRequest> {
  @Override
  public Class<?> getCodeClass(JoinPointRequest joinPointRequest) {
    return joinPointRequest.method().getDeclaringClass();
  }

  @Override
  public String getCodeMethodName(JoinPointRequest joinPointRequest) {
    return joinPointRequest.method().getName();
  }
}
