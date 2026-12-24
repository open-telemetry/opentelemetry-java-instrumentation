/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.mybatis.v3_2;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.instrumentation.api.incubator.semconv.util.ClassAndMethod;
import io.opentelemetry.instrumentation.api.incubator.semconv.util.ClassAndMethodAttributesGetter;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.instrumenter.SpanKindExtractor;
import io.opentelemetry.instrumentation.api.semconv.code.CodeAttributesExtractor;
import io.opentelemetry.instrumentation.api.semconv.code.CodeSpanNameExtractor;

public class MyBatisSingletons {
  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.mybatis-3.2";
  private static final Instrumenter<ClassAndMethod, Void> instrumenter;

  static {
    ClassAndMethodAttributesGetter codeAttributesGetter = new ClassAndMethodAttributesGetter();

    instrumenter =
        Instrumenter.<ClassAndMethod, Void>builder(
                GlobalOpenTelemetry.get(),
                INSTRUMENTATION_NAME,
                CodeSpanNameExtractor.create(codeAttributesGetter))
            .addAttributesExtractor(CodeAttributesExtractor.create(codeAttributesGetter))
            .buildInstrumenter(SpanKindExtractor.alwaysInternal());
  }

  public static Instrumenter<ClassAndMethod, Void> instrumenter() {
    return instrumenter;
  }

  private MyBatisSingletons() {}
}
