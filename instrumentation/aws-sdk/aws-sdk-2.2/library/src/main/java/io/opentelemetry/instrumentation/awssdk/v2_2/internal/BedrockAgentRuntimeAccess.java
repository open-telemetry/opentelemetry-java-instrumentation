/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v2_2.internal;

import io.opentelemetry.api.common.Value;
import io.opentelemetry.javaagent.tooling.muzzle.NoMuzzle;
import javax.annotation.Nullable;
import software.amazon.awssdk.core.SdkRequest;
import software.amazon.awssdk.core.interceptor.ExecutionAttributes;

final class BedrockAgentRuntimeAccess {

  private static final boolean ENABLED;

  static {
    boolean isEnabled = true;
    if (!PluginImplUtil.isImplPresent("BedrockAgentRuntimeImpl")) {
      // Muzzle disabled the instrumentation.
      isEnabled = false;
    } else {
      try {
        Class.forName(
            "software.amazon.awssdk.services.bedrockagentruntime.model.InvokeAgentRequest");
      } catch (ClassNotFoundException ignored) {
        // Application does not include library
        isEnabled = false;
      }
    }
    ENABLED = isEnabled;
  }

  @NoMuzzle
  static boolean isBedrockAgentRuntimeRequest(SdkRequest request) {
    return ENABLED && BedrockAgentRuntimeImpl.isBedrockAgentRuntimeRequest(request);
  }

  @Nullable
  @NoMuzzle
  static String getAgentId(ExecutionAttributes executionAttributes) {
    return ENABLED ? BedrockAgentRuntimeImpl.getAgentId(executionAttributes) : null;
  }

  @Nullable
  @NoMuzzle
  static String getAgentVersion(ExecutionAttributes executionAttributes) {
    return ENABLED ? BedrockAgentRuntimeImpl.getAgentVersion(executionAttributes) : null;
  }

  @Nullable
  @NoMuzzle
  static String getConversationId(ExecutionAttributes executionAttributes) {
    return ENABLED ? BedrockAgentRuntimeImpl.getConversationId(executionAttributes) : null;
  }

  @Nullable
  @NoMuzzle
  static Value<?> getInputMessages(ExecutionAttributes executionAttributes) {
    return ENABLED ? BedrockAgentRuntimeImpl.getInputMessages(executionAttributes) : null;
  }

  private BedrockAgentRuntimeAccess() {}
}
