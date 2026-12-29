/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v2_2.internal;

import io.opentelemetry.api.common.Value;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiAgentAttributesGetter;
import javax.annotation.Nullable;
import software.amazon.awssdk.core.interceptor.ExecutionAttributes;

class BedrockAgentRuntimeAttributesGetter
    implements GenAiAgentAttributesGetter<ExecutionAttributes, Response> {

  @Override
  public String getProviderName(ExecutionAttributes executionAttributes) {
    return BedrockRuntimeAttributesGetter.GenAiProviderNameIncubatingValues.AWS_BEDROCK;
  }

  @Nullable
  @Override
  public String getAgentId(ExecutionAttributes executionAttributes) {
    return BedrockAgentRuntimeAccess.getAgentId(executionAttributes);
  }

  @Nullable
  @Override
  public String getAgentVersion(ExecutionAttributes executionAttributes) {
    return BedrockAgentRuntimeAccess.getAgentVersion(executionAttributes);
  }

  @Nullable
  @Override
  public String getConversationId(ExecutionAttributes executionAttributes) {
    return BedrockAgentRuntimeAccess.getConversationId(executionAttributes);
  }

  @Nullable
  @Override
  public Value<?> getInputMessages(ExecutionAttributes executionAttributes) {
    return BedrockAgentRuntimeAccess.getInputMessages(executionAttributes);
  }
}
