/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.data.v1_8;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.instrumentation.api.incubator.semconv.util.ClassAndMethod;
import io.opentelemetry.instrumentation.api.incubator.semconv.util.ClassAndMethodAttributesGetter;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.semconv.code.CodeAttributesExtractor;
import io.opentelemetry.instrumentation.api.semconv.code.CodeSpanNameExtractor;

public class SpringDataSingletons {

  private static final Instrumenter<ClassAndMethod, Void> instrumenter;

  static {
    ClassAndMethodAttributesGetter codeAttributesGetter = new ClassAndMethodAttributesGetter();

    instrumenter =
        Instrumenter.<ClassAndMethod, Void>builder(
                GlobalOpenTelemetry.get(),
                "io.opentelemetry.spring-data-1.8",
                CodeSpanNameExtractor.create(codeAttributesGetter))
            .addAttributesExtractor(CodeAttributesExtractor.create(codeAttributesGetter))
            .buildInstrumenter();
  }

  public static Instrumenter<ClassAndMethod, Void> instrumenter() {
    return instrumenter;
  }

  private SpringDataSingletons() {}
}
