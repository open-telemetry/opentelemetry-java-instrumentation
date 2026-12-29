/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v2_2.internal;

import static io.opentelemetry.instrumentation.awssdk.v2_2.internal.TracingExecutionInterceptor.SDK_REQUEST_ATTRIBUTE;
import static java.util.Collections.singletonList;

import io.opentelemetry.api.common.KeyValue;
import io.opentelemetry.api.common.Value;
import javax.annotation.Nullable;
import software.amazon.awssdk.core.SdkRequest;
import software.amazon.awssdk.core.interceptor.ExecutionAttributes;
import software.amazon.awssdk.services.bedrockagentruntime.model.InvokeAgentRequest;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class BedrockAgentRuntimeImpl {

  static boolean isBedrockAgentRuntimeRequest(SdkRequest request) {
    return request instanceof InvokeAgentRequest;
  }

  @Nullable
  static String getAgentId(ExecutionAttributes executionAttributes) {
    SdkRequest request = executionAttributes.getAttribute(SDK_REQUEST_ATTRIBUTE);
    if (request instanceof InvokeAgentRequest) {
      return nonEmpty(((InvokeAgentRequest) request).agentId());
    }
    return null;
  }

  @Nullable
  static String getAgentVersion(ExecutionAttributes executionAttributes) {
    SdkRequest request = executionAttributes.getAttribute(SDK_REQUEST_ATTRIBUTE);
    if (request instanceof InvokeAgentRequest) {
      return nonEmpty(((InvokeAgentRequest) request).agentAliasId());
    }
    return null;
  }

  @Nullable
  static String getConversationId(ExecutionAttributes executionAttributes) {
    SdkRequest request = executionAttributes.getAttribute(SDK_REQUEST_ATTRIBUTE);
    if (request instanceof InvokeAgentRequest) {
      return nonEmpty(((InvokeAgentRequest) request).sessionId());
    }
    return null;
  }

  @Nullable
  static Value<?> getInputMessages(ExecutionAttributes executionAttributes) {
    SdkRequest request = executionAttributes.getAttribute(SDK_REQUEST_ATTRIBUTE);
    if (request instanceof InvokeAgentRequest) {
      String inputText = nonEmpty(((InvokeAgentRequest) request).inputText());
      if (inputText != null) {
        return Value.of(
            singletonList(
                Value.of(
                    KeyValue.of("role", Value.of("user")),
                    KeyValue.of(
                        "parts",
                        Value.of(
                            singletonList(
                                Value.of(
                                    KeyValue.of("type", Value.of("text")),
                                    KeyValue.of("content", Value.of(inputText)))))))));
      }
    }
    return null;
  }

  @Nullable
  private static String nonEmpty(@Nullable String value) {
    return value == null || value.isEmpty() ? null : value;
  }

  private BedrockAgentRuntimeImpl() {}
}
