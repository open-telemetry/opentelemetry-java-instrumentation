/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.instrumentation.api.incubator.config.internal.DeclarativeConfigUtil;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiRetrievalAttributesExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiRetrievalMetrics;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiRetrievalSpanNameExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.internal.GenAiSchemaUrls;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.instrumenter.SpanKindExtractor;
import java.util.List;
import org.springframework.ai.document.Document;

class SpringAiRetrievalSingletons {
  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.spring-ai-1.0";
  private static final Instrumenter<SpringAiRetrievalRequest, List<Document>> retrievalInstrumenter;

  static {
    boolean captureMessageContent =
        DeclarativeConfigUtil.getInstrumentationConfig(GlobalOpenTelemetry.get(), "common")
            .get("gen_ai")
            .getBoolean("capture_message_content", false);
    SpringAiRetrievalAttributesGetter getter = new SpringAiRetrievalAttributesGetter();
    retrievalInstrumenter =
        Instrumenter.<SpringAiRetrievalRequest, List<Document>>builder(
                GlobalOpenTelemetry.get(),
                INSTRUMENTATION_NAME,
                GenAiRetrievalSpanNameExtractor.create(getter))
            .setSchemaUrl(GenAiSchemaUrls.GEN_AI_V0_1_0_SCHEMA_URL)
            .addAttributesExtractor(
                GenAiRetrievalAttributesExtractor.builder(getter)
                    .setCaptureMessageContent(captureMessageContent)
                    .build())
            .addOperationMetrics(GenAiRetrievalMetrics.get())
            .buildInstrumenter(SpanKindExtractor.alwaysInternal());
  }

  static Instrumenter<SpringAiRetrievalRequest, List<Document>> retrievalInstrumenter() {
    return retrievalInstrumenter;
  }

  private SpringAiRetrievalSingletons() {}
}
