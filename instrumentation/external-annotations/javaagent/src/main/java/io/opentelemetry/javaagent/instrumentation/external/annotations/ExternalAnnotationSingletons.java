/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.external.annotations;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.instrumentation.api.incubator.semconv.util.ClassAndMethod;
import io.opentelemetry.instrumentation.api.incubator.semconv.util.ClassAndMethodAttributesGetter;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.semconv.code.CodeAttributesExtractor;
import io.opentelemetry.instrumentation.api.semconv.code.CodeSpanNameExtractor;

class ExternalAnnotationSingletons {

  private static final Instrumenter<ClassAndMethod, Void> instrumenter;

  static {
    ClassAndMethodAttributesGetter codeAttributesGetter = new ClassAndMethodAttributesGetter();

    instrumenter =
        Instrumenter.<ClassAndMethod, Void>builder(
                GlobalOpenTelemetry.get(),
                "io.opentelemetry.external-annotations",
                CodeSpanNameExtractor.create(codeAttributesGetter))
            .addAttributesExtractor(CodeAttributesExtractor.create(codeAttributesGetter))
            .buildInstrumenter();
  }

  static Instrumenter<ClassAndMethod, Void> instrumenter() {
    return instrumenter;
  }

  private ExternalAnnotationSingletons() {}
}
