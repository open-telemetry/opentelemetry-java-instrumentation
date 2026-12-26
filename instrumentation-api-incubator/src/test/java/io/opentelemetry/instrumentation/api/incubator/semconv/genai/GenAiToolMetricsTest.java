/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.genai;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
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

class GenAiToolMetricsTest {

  private static final AttributeKey<String> GEN_AI_TOOL_NAME = stringKey("gen_ai.tool.name");
  private static final AttributeKey<String> GEN_AI_TOOL_TYPE = stringKey("gen_ai.tool.type");
  private static final AttributeKey<String> GEN_AI_AGENT_NAME = stringKey("gen_ai.agent.name");
  private static final AttributeKey<String> GEN_AI_TOOL_DESCRIPTION =
      stringKey("gen_ai.tool.description");

  @RegisterExtension final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  @Test
  void collectsMetrics() {
    InMemoryMetricReader metricReader = InMemoryMetricReader.create();
    SdkMeterProvider meterProvider =
        SdkMeterProvider.builder().registerMetricReader(metricReader).build();
    cleanup.deferCleanup(meterProvider);
    OperationListener listener = GenAiToolMetrics.get().create(meterProvider.get("test"));

    Context context =
        listener.onStart(
            Context.root(),
            Attributes.builder()
                .put(GEN_AI_TOOL_NAME, "get_weather")
                .put(GEN_AI_TOOL_TYPE, "function")
                .put(GEN_AI_AGENT_NAME, "weather-agent")
                .put(GEN_AI_TOOL_DESCRIPTION, "ignored by advice")
                .build(),
            0);
    listener.onEnd(
        context,
        Attributes.builder().put(ERROR_TYPE, "java.lang.IllegalStateException").build(),
        SECONDS.toNanos(2));

    assertThat(metricReader.collectAllMetrics())
        .satisfiesExactlyInAnyOrder(metric ->
            assertThat(metric)
                .hasName("gen_ai.execute_tool.duration")
                .hasDescription("The duration of a single tool execution.")
                .hasUnit("s")
                .hasHistogramPointsSatisfying(point ->
                    point
                        .hasCount(1)
                        .hasSum(2)
                        .hasAttributesSatisfyingExactly(
                            equalTo(GEN_AI_TOOL_NAME, "get_weather"),
                            equalTo(GEN_AI_TOOL_TYPE, "function"),
                            equalTo(GEN_AI_AGENT_NAME, "weather-agent"),
                            equalTo(ERROR_TYPE, "java.lang.IllegalStateException"))));
  }
}
