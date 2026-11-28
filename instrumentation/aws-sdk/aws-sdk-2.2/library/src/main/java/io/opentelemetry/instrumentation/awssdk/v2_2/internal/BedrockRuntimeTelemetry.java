/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v2_2.internal;

import static io.opentelemetry.instrumentation.api.incubator.semconv.genai.internal.GenAiExceptionEventExtractors.setGenAiClientExceptionEventExtractor;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.logs.Logger;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiAttributesExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiClientMetrics;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiSpanNameExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.internal.GenAiSchemaUrls;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.instrumenter.SpanKindExtractor;
import io.opentelemetry.instrumentation.api.internal.SpanKey;
import io.opentelemetry.javaagent.tooling.muzzle.NoMuzzle;
import software.amazon.awssdk.core.SdkRequest;
import software.amazon.awssdk.core.SdkResponse;
import software.amazon.awssdk.core.interceptor.ExecutionAttributes;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeAsyncClient;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class BedrockRuntimeTelemetry {
  private final Instrumenter<ExecutionAttributes, Response> instrumenter;
  private final Logger eventLogger;
  private final boolean captureMessageContent;

  public BedrockRuntimeTelemetry(
      OpenTelemetry openTelemetry,
      AwsSdkInstrumenterFactory instrumenterFactory,
      boolean captureMessageContent) {
    BedrockRuntimeAttributesGetter getter = new BedrockRuntimeAttributesGetter();
    this.instrumenter =
        AwsSdkInstrumenterFactory.createInstrumenter(
            openTelemetry,
            GenAiSpanNameExtractor.create(getter),
            SpanKindExtractor.alwaysClient(),
            instrumenterFactory.attributesExtractors(),
            builder -> {
              builder
                  .addAttributesExtractor(GenAiAttributesExtractor.create(getter))
                  .addAttributesExtractor(new BedrockRuntimeAttributesExtractor())
                  .addOperationMetrics(GenAiClientMetrics.get())
                  .setSchemaUrl(GenAiSchemaUrls.SCHEMA_URL);
              setGenAiClientExceptionEventExtractor(builder);
            },
            true);
    this.eventLogger =
        openTelemetry
            .getLogsBridge()
            .loggerBuilder(AwsSdkInstrumenterFactory.INSTRUMENTATION_NAME)
            .setSchemaUrl(GenAiSchemaUrls.SCHEMA_URL)
            .build();
    this.captureMessageContent = captureMessageContent;
  }

  Instrumenter<ExecutionAttributes, Response> instrumenter() {
    return instrumenter;
  }

  static boolean shouldUseInstrumenter(Context context, SdkRequest request) {
    // Preserve the regular AWS span beneath an already active GenAI span.
    return BedrockRuntimeAccess.isBedrockRuntimeRequest(request)
        && SpanKey.GEN_AI_CLIENT.fromContextOrNull(context) == null;
  }

  void recordRequestEvents(
      Context context, ExecutionAttributes executionAttributes, SdkRequest request) {
    if (BedrockRuntimeAccess.isBedrockRuntimeRequest(request)) {
      BedrockRuntimeAccess.recordRequestEvents(
          context, eventLogger, executionAttributes, request, captureMessageContent);
    }
  }

  void recordResponseEvents(
      Context context, ExecutionAttributes executionAttributes, SdkResponse response) {
    if (BedrockRuntimeAccess.isBedrockRuntimeResponse(response)) {
      BedrockRuntimeAccess.recordResponseEvents(
          context, eventLogger, executionAttributes, response, captureMessageContent);
    }
  }

  @NoMuzzle
  public BedrockRuntimeAsyncClient instrument(BedrockRuntimeAsyncClient client) {
    return BedrockRuntimeImpl.wrap(client, eventLogger, captureMessageContent);
  }
}
