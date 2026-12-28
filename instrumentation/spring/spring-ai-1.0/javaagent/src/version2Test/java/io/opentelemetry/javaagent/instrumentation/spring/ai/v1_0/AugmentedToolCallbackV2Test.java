/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.api.trace.SpanKind.INTERNAL;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.augment.AugmentedToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

class AugmentedToolCallbackV2Test {

  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.spring-ai-1.0";
  private static final AttributeKey<String> GEN_AI_TOOL_NAME = stringKey("gen_ai.tool.name");
  private static final AttributeKey<String> GEN_AI_TOOL_TYPE = stringKey("gen_ai.tool.type");

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  record ThinkingArgs(String reason) {}

  @Test
  void augmentedToolCallbackForwardingProducesSingleSpanAndMetric() {
    ToolCallback delegate =
        new ToolCallbackTest.SimpleToolCallback(
            "get_weather", "Look up the current weather", "\"sunny\"");
    ToolCallback augmented = new AugmentedToolCallback<>(delegate, ThinkingArgs.class, null, true);

    String result =
        testing.runWithSpan(
            "parent", () -> augmented.call("{\"location\":\"Paris\",\"reason\":\"user asked\"}"));
    assertThat(result).isEqualTo("\"sunny\"");

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasKind(INTERNAL).hasNoParent(),
            span ->
                span.hasName("execute_tool get_weather")
                    .hasKind(INTERNAL)
                    .hasParent(trace.getSpan(0))
                    .hasStatus(StatusData.unset())));

    testing.waitAndAssertMetrics(
        INSTRUMENTATION_NAME,
        "gen_ai.execute_tool.duration",
        metrics ->
            metrics.anySatisfy(metric ->
                assertThat(metric)
                    .hasUnit("s")
                    .hasHistogramSatisfying(histogram ->
                        histogram.hasPointsSatisfying(point ->
                            point
                                .hasCount(1)
                                .hasAttributesSatisfyingExactly(
                                    equalTo(GEN_AI_TOOL_NAME, "get_weather"),
                                    equalTo(GEN_AI_TOOL_TYPE, "function"))))));
  }

  @Test
  void augmentedToolCallbackPreservesNestedDistinctToolSpan() {
    ToolCallback innerTool =
        new ToolCallbackTest.SimpleToolCallback("inner_tool", "Inner helper tool", "\"ok\"");
    ToolCallback delegate =
        new ToolCallback() {
          private final ToolDefinition def =
              ToolDefinition.builder()
                  .name("outer_tool")
                  .description("Outer tool")
                  .inputSchema("{\"type\":\"object\"}")
                  .build();

          @Override
          public ToolDefinition getToolDefinition() {
            return def;
          }

          @Override
          public String call(String toolInput) {
            return innerTool.call("{\"query\":\"nested\"}");
          }
        };
    ToolCallback augmented = new AugmentedToolCallback<>(delegate, ThinkingArgs.class, null, true);

    String result =
        testing.runWithSpan(
            "parent", () -> augmented.call("{\"query\":\"top\",\"reason\":\"delegate\"}"));
    assertThat(result).isEqualTo("\"ok\"");

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasKind(INTERNAL).hasNoParent(),
            span ->
                span.hasName("execute_tool outer_tool")
                    .hasKind(INTERNAL)
                    .hasParent(trace.getSpan(0))
                    .hasStatus(StatusData.unset()),
            span ->
                span.hasName("execute_tool inner_tool")
                    .hasKind(INTERNAL)
                    .hasParent(trace.getSpan(1))
                    .hasStatus(StatusData.unset())));
  }
}
