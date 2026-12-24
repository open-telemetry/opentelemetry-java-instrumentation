/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.common.response;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.instrumentation.api.incubator.semconv.util.ClassAndMethod;
import io.opentelemetry.instrumentation.api.incubator.semconv.util.ClassAndMethodAttributesGetter;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.semconv.code.CodeAttributesExtractor;
import io.opentelemetry.instrumentation.api.semconv.code.CodeSpanNameExtractor;

public class ResponseInstrumenterFactory {

  public static Instrumenter<ClassAndMethod, Void> createInstrumenter(String instrumentationName) {
    ClassAndMethodAttributesGetter codeAttributesGetter = new ClassAndMethodAttributesGetter();
    return Instrumenter.<ClassAndMethod, Void>builder(
            GlobalOpenTelemetry.get(),
            instrumentationName,
            CodeSpanNameExtractor.create(codeAttributesGetter))
        .addAttributesExtractor(CodeAttributesExtractor.create(codeAttributesGetter))
        .buildInstrumenter();
  }

  private ResponseInstrumenterFactory() {}
}
