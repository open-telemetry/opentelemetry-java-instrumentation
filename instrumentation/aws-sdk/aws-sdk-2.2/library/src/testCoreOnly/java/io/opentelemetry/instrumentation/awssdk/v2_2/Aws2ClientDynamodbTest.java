/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v2_2;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;

class Aws2ClientDynamodbTest extends AbstractAws2ClientCoreTest {
  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @Test
  void testBedrockAbsent() {
    assertThatThrownBy(() ->
            Class.forName(
                "software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeAsyncClient"))
        .isInstanceOf(ClassNotFoundException.class);
    AwsSdkTelemetry.create(getTesting().getOpenTelemetry()).createExecutionInterceptor();
  }

  @Override
  protected InstrumentationExtension getTesting() {
    return testing;
  }

  @Override
  protected ClientOverrideConfiguration.Builder createOverrideConfigurationBuilder() {
    return ClientOverrideConfiguration.builder()
        .addExecutionInterceptor(
            AwsSdkTelemetry.builder(getTesting().getOpenTelemetry())
                .setCaptureExperimentalSpanAttributes(captureExperimentalSpanAttributes())
                .setUseConfiguredPropagatorForMessaging(isSqsAttributeInjectionEnabled())
                .build()
                .createExecutionInterceptor());
  }
}
