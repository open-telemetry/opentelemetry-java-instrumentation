/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v2_2.autoconfigure;

import static java.util.Objects.requireNonNull;

import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeAsyncClient;

/** Explicit client wrappers using the telemetry configured by the AWS SDK interceptor SPI. */
public final class AwsSdkAutoconfigure {

  /**
   * Returns a wrapper that captures Bedrock streaming response telemetry.
   *
   * <p>The AWS SDK automatically registers this artifact's tracing interceptor. Call this method
   * explicitly to capture streaming responses as well. Message content capture uses the same
   * configuration as the interceptor and is disabled by default.
   */
  public static BedrockRuntimeAsyncClient instrumentBedrockRuntimeClient(
      BedrockRuntimeAsyncClient client) {
    return AwsSdkSingletons.telemetry()
        .instrumentBedrockRuntimeClient(requireNonNull(client, "client"));
  }

  private AwsSdkAutoconfigure() {}
}
