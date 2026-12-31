/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.genai;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static java.util.concurrent.TimeUnit.SECONDS;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.OperationListener;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.sdk.metrics.SdkMeterProvider;
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricReader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class GenAiClientAgentMetricsTest {

  private static final AttributeKey<String> GEN_AI_OPERATION_NAME =
      stringKey("gen_ai.operation.name");
  private static final AttributeKey<String> GEN_AI_PROVIDER_NAME =
      stringKey("gen_ai.provider.name");
  private static final AttributeKey<String> GEN_AI_AGENT_NAME = stringKey("gen_ai.agent.name");
  private static final AttributeKey<String> GEN_AI_AGENT_ID = stringKey("gen_ai.agent.id");
  private static final AttributeKey<String> GEN_AI_REQUEST_MODEL =
      stringKey("gen_ai.request.model");

  @RegisterExtension final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  @Test
  void collectsMetrics() {
    InMemoryMetricReader metricReader = InMemoryMetricReader.create();
    SdkMeterProvider meterProvider =
        SdkMeterProvider.builder().registerMetricReader(metricReader).build();
    cleanup.deferCleanup(meterProvider);
    OperationListener listener = GenAiClientAgentMetrics.get().create(meterProvider.get("test"));

    Context context =
        listener.onStart(
            Context.root(),
            Attributes.builder()
                .put(GEN_AI_OPERATION_NAME, "invoke_agent")
                .put(GEN_AI_PROVIDER_NAME, "aws.bedrock")
                .put(GEN_AI_AGENT_NAME, "Math Tutor")
                .put(GEN_AI_AGENT_ID, "ignored-by-advice")
                .put(GEN_AI_REQUEST_MODEL, "claude-3-5-sonnet")
                .put(SERVER_ADDRESS, "bedrock-agent-runtime.us-east-1.amazonaws.com")
                .put(SERVER_PORT, 443)
                .build(),
            0);
    listener.onEnd(
        context,
        Attributes.builder().put(ERROR_TYPE, "java.lang.IllegalStateException").build(),
        SECONDS.toNanos(2));

    assertThat(metricReader.collectAllMetrics())
        .satisfiesExactlyInAnyOrder(metric ->
            assertThat(metric)
                .hasName("gen_ai.client.invoke_agent.duration")
                .hasDescription("GenAI client invoke agent operation duration.")
                .hasUnit("s")
                .hasHistogramPointsSatisfying(point ->
                    point
                        .hasCount(1)
                        .hasSum(2)
                        .hasBucketBoundaries(
                            0.01, 0.02, 0.04, 0.08, 0.16, 0.32, 0.64, 1.28, 2.56, 5.12, 10.24,
                            20.48, 40.96, 81.92)
                        .hasAttributesSatisfyingExactly(
                            equalTo(GEN_AI_OPERATION_NAME, "invoke_agent"),
                            equalTo(GEN_AI_PROVIDER_NAME, "aws.bedrock"),
                            equalTo(GEN_AI_AGENT_NAME, "Math Tutor"),
                            equalTo(GEN_AI_REQUEST_MODEL, "claude-3-5-sonnet"),
                            equalTo(
                                SERVER_ADDRESS, "bedrock-agent-runtime.us-east-1.amazonaws.com"),
                            equalTo(SERVER_PORT, 443),
                            equalTo(ERROR_TYPE, "java.lang.IllegalStateException"))));
  }
}
