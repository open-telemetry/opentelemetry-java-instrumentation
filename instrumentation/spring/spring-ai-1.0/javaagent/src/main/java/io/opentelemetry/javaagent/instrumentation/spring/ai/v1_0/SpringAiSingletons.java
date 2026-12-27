/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0;

import static io.opentelemetry.instrumentation.api.incubator.semconv.genai.internal.GenAiExceptionEventExtractors.setGenAiClientInferenceExceptionEventExtractor;
import static io.opentelemetry.instrumentation.api.incubator.semconv.genai.internal.GenAiExceptionEventExtractors.setGenAiExecuteToolExceptionEventExtractor;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.logs.Logger;
import io.opentelemetry.instrumentation.api.incubator.config.internal.DeclarativeConfigUtil;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiAttributesExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiClientMetrics;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiSpanNameExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiToolAttributesExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiToolMetrics;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.internal.GenAiSchemaUrls;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.instrumenter.InstrumenterBuilder;
import io.opentelemetry.instrumentation.api.instrumenter.SpanKindExtractor;

class SpringAiSingletons {
  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.spring-ai-1.0";
  private static final Instrumenter<SpringAiRequest, SpringAiResponse> instrumenter;
  private static final Instrumenter<SpringAiToolRequest, String> toolInstrumenter;
  private static final Logger eventLogger =
      GlobalOpenTelemetry.get()
          .getLogsBridge()
          .loggerBuilder(INSTRUMENTATION_NAME)
          .setSchemaUrl(GenAiSchemaUrls.SCHEMA_URL)
          .build();
  private static final boolean CAPTURE_MESSAGE_CONTENT =
      DeclarativeConfigUtil.getInstrumentationConfig(GlobalOpenTelemetry.get(), "common")
          .get("gen_ai")
          .getBoolean("capture_message_content", false);

  static {
    SpringAiAttributesGetter getter = new SpringAiAttributesGetter();
    InstrumenterBuilder<SpringAiRequest, SpringAiResponse> builder =
        Instrumenter.<SpringAiRequest, SpringAiResponse>builder(
                GlobalOpenTelemetry.get(),
                INSTRUMENTATION_NAME,
                GenAiSpanNameExtractor.create(getter))
            .setSchemaUrl(GenAiSchemaUrls.SCHEMA_URL)
            .addAttributesExtractor(GenAiAttributesExtractor.create(getter))
            .addOperationMetrics(GenAiClientMetrics.get());
    setGenAiClientInferenceExceptionEventExtractor(builder);
    instrumenter = builder.buildInstrumenter(SpanKindExtractor.alwaysClient());

    SpringAiToolAttributesGetter toolGetter = new SpringAiToolAttributesGetter();
    InstrumenterBuilder<SpringAiToolRequest, String> toolBuilder =
        Instrumenter.<SpringAiToolRequest, String>builder(
                GlobalOpenTelemetry.get(),
                INSTRUMENTATION_NAME,
                GenAiSpanNameExtractor.create(toolGetter))
            .setSchemaUrl(GenAiSchemaUrls.GEN_AI_V0_1_0_SCHEMA_URL)
            .addAttributesExtractor(
                GenAiToolAttributesExtractor.builder(toolGetter)
                    .setCaptureMessageContent(CAPTURE_MESSAGE_CONTENT)
                    .build())
            .addOperationMetrics(GenAiToolMetrics.get());
    setGenAiExecuteToolExceptionEventExtractor(toolBuilder);
    toolInstrumenter = toolBuilder.buildInstrumenter(SpanKindExtractor.alwaysInternal());
  }

  static Instrumenter<SpringAiRequest, SpringAiResponse> instrumenter() {
    return instrumenter;
  }

  static Instrumenter<SpringAiToolRequest, String> toolInstrumenter() {
    return toolInstrumenter;
  }

  static Logger eventLogger() {
    return eventLogger;
  }

  static boolean captureMessageContent() {
    return CAPTURE_MESSAGE_CONTENT;
  }

  private SpringAiSingletons() {}
}
