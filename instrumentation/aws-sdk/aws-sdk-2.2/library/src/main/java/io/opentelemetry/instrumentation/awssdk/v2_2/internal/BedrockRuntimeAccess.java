/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v2_2.internal;

import io.opentelemetry.api.logs.Logger;
import io.opentelemetry.context.Context;
import io.opentelemetry.javaagent.tooling.muzzle.NoMuzzle;
import java.util.List;
import javax.annotation.Nullable;
import software.amazon.awssdk.core.SdkRequest;
import software.amazon.awssdk.core.SdkResponse;
import software.amazon.awssdk.core.interceptor.ExecutionAttributes;

final class BedrockRuntimeAccess {
  private BedrockRuntimeAccess() {}

  private static final boolean ENABLED;

  static {
    boolean isEnabled = true;
    if (!PluginImplUtil.isImplPresent("BedrockRuntimeImpl")) {
      // Muzzle disabled the instrumentation.
      isEnabled = false;
    } else {
      try {
        Class.forName("software.amazon.awssdk.services.bedrockruntime.model.ConverseRequest");
      } catch (ClassNotFoundException ignored) {
        // Application does not include library
        isEnabled = false;
      }
    }
    ENABLED = isEnabled;
  }

  @NoMuzzle
  static boolean isBedrockRuntimeRequest(SdkRequest request) {
    return ENABLED && BedrockRuntimeImpl.isBedrockRuntimeRequest(request);
  }

  @NoMuzzle
  static boolean isBedrockRuntimeResponse(SdkResponse response) {
    return ENABLED && BedrockRuntimeImpl.isBedrockRuntimeResponse(response);
  }

  @NoMuzzle
  static void maybeParseInvokeModelRequest(
      ExecutionAttributes executionAttributes, SdkRequest request) {
    if (ENABLED) {
      BedrockRuntimeImpl.maybeParseInvokeModelRequest(executionAttributes, request);
    }
  }

  @NoMuzzle
  static void maybeParseInvokeModelResponse(
      ExecutionAttributes executionAttributes, SdkResponse response) {
    if (ENABLED) {
      BedrockRuntimeImpl.maybeParseInvokeModelResponse(executionAttributes, response);
    }
  }

  @Nullable
  @NoMuzzle
  static String getModelId(ExecutionAttributes executionAttributes) {
    return ENABLED ? BedrockRuntimeImpl.getModelId(executionAttributes) : null;
  }

  @Nullable
  @NoMuzzle
  static String getGuardrailIdentifier(ExecutionAttributes executionAttributes) {
    return ENABLED ? BedrockRuntimeImpl.getGuardrailIdentifier(executionAttributes) : null;
  }

  @Nullable
  @NoMuzzle
  static String getOperationName(ExecutionAttributes executionAttributes) {
    return ENABLED ? BedrockRuntimeImpl.getOperationName(executionAttributes) : null;
  }

  @NoMuzzle
  static boolean isInference(ExecutionAttributes executionAttributes) {
    return ENABLED && BedrockRuntimeImpl.isInference(executionAttributes);
  }

  @NoMuzzle
  static boolean isRequestStreaming(ExecutionAttributes executionAttributes) {
    return ENABLED && BedrockRuntimeImpl.isRequestStreaming(executionAttributes);
  }

  @Nullable
  @NoMuzzle
  static Long getMaxTokens(ExecutionAttributes executionAttributes) {
    return ENABLED ? BedrockRuntimeImpl.getMaxTokens(executionAttributes) : null;
  }

  @Nullable
  @NoMuzzle
  static Double getTemperature(ExecutionAttributes executionAttributes) {
    return ENABLED ? BedrockRuntimeImpl.getTemperature(executionAttributes) : null;
  }

  @Nullable
  @NoMuzzle
  static Double getTopP(ExecutionAttributes executionAttributes) {
    return ENABLED ? BedrockRuntimeImpl.getTopP(executionAttributes) : null;
  }

  @Nullable
  @NoMuzzle
  static List<String> getStopSequences(ExecutionAttributes executionAttributes) {
    return ENABLED ? BedrockRuntimeImpl.getStopSequences(executionAttributes) : null;
  }

  @Nullable
  @NoMuzzle
  static List<String> getStopReasons(ExecutionAttributes executionAttributes, Response response) {
    return ENABLED ? BedrockRuntimeImpl.getStopReasons(executionAttributes, response) : null;
  }

  @Nullable
  @NoMuzzle
  static Long getUsageInputTokens(ExecutionAttributes executionAttributes, Response response) {
    return ENABLED ? BedrockRuntimeImpl.getUsageInputTokens(executionAttributes, response) : null;
  }

  @Nullable
  @NoMuzzle
  static Long getUsageCacheReadInputTokens(Response response) {
    return ENABLED ? BedrockRuntimeImpl.getUsageCacheReadInputTokens(response) : null;
  }

  @Nullable
  @NoMuzzle
  static Long getUsageCacheCreationInputTokens(Response response) {
    return ENABLED ? BedrockRuntimeImpl.getUsageCacheCreationInputTokens(response) : null;
  }

  @Nullable
  @NoMuzzle
  static Long getUsageOutputTokens(ExecutionAttributes executionAttributes, Response response) {
    return ENABLED ? BedrockRuntimeImpl.getUsageOutputTokens(executionAttributes, response) : null;
  }

  @NoMuzzle
  static void recordRequestEvents(
      Context otelContext,
      Logger eventLogger,
      ExecutionAttributes executionAttributes,
      SdkRequest request,
      boolean captureMessageContent) {
    if (ENABLED) {
      BedrockRuntimeImpl.recordRequestEvents(
          otelContext, eventLogger, executionAttributes, request, captureMessageContent);
    }
  }

  @NoMuzzle
  static void recordResponseEvents(
      Context otelContext,
      Logger eventLogger,
      ExecutionAttributes executionAttributes,
      SdkResponse response,
      boolean captureMessageContent) {
    if (ENABLED) {
      BedrockRuntimeImpl.recordResponseEvents(
          otelContext, eventLogger, executionAttributes, response, captureMessageContent);
    }
  }
}
