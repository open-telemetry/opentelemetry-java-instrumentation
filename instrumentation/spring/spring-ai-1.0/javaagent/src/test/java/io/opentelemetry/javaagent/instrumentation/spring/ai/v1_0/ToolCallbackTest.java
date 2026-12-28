/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.api.common.AttributeKey.valueKey;
import static io.opentelemetry.api.trace.SpanKind.INTERNAL;
import static io.opentelemetry.instrumentation.api.internal.SemconvExceptionSignal.emitExceptionAsLogs;
import static io.opentelemetry.instrumentation.api.internal.SemconvExceptionSignal.emitExceptionAsSpanEvents;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static java.util.Collections.emptyMap;
import static java.util.Collections.singletonMap;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.KeyValue;
import io.opentelemetry.api.common.Value;
import io.opentelemetry.api.logs.Severity;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import javax.annotation.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

class ToolCallbackTest {

  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.spring-ai-1.0";
  private static final String TOOL_NAME = "get_weather";
  private static final String TOOL_DESCRIPTION = "Look up the current weather";
  private static final String TOOL_INPUT = "{\"location\":\"Paris\"}";
  private static final String TOOL_RESULT = "{\"temp\":57,\"condition\":\"rainy\"}";
  private static final boolean CAPTURE_MESSAGE_CONTENT =
      Boolean.getBoolean("otel.instrumentation.genai.capture-message-content");

  private static final AttributeKey<String> GEN_AI_OPERATION_NAME =
      stringKey("gen_ai.operation.name");
  private static final AttributeKey<String> GEN_AI_TOOL_NAME = stringKey("gen_ai.tool.name");
  private static final AttributeKey<String> GEN_AI_TOOL_DESCRIPTION =
      stringKey("gen_ai.tool.description");
  private static final AttributeKey<String> GEN_AI_TOOL_TYPE = stringKey("gen_ai.tool.type");
  private static final AttributeKey<Value<?>> GEN_AI_TOOL_CALL_ARGUMENTS =
      valueKey("gen_ai.tool.call.arguments");
  private static final AttributeKey<Value<?>> GEN_AI_TOOL_CALL_RESULT =
      valueKey("gen_ai.tool.call.result");

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void callRecordsToolSpanAndDurationMetric() {
    ToolCallback callback = new SimpleToolCallback(TOOL_NAME, TOOL_DESCRIPTION, TOOL_RESULT);

    String result = testing.runWithSpan("parent", () -> callback.call(TOOL_INPUT));
    assertThat(result).isEqualTo(TOOL_RESULT);

    assertSuccessTrace();
    assertSuccessMetric();
  }

  @Test
  void callWithContextDelegatingToCallDoesNotCreateDuplicateSpan() {
    ToolCallback callback = new SimpleToolCallback(TOOL_NAME, TOOL_DESCRIPTION, TOOL_RESULT);
    ToolContext toolContext = new ToolContext(emptyMap());

    String result = testing.runWithSpan("parent", () -> callback.call(TOOL_INPUT, toolContext));
    assertThat(result).isEqualTo(TOOL_RESULT);

    assertSuccessTrace();
    assertSuccessMetric();
  }

  @Test
  void callWithContextOverrideRecordsSingleToolSpan() {
    ToolCallback callback = new ContextAwareToolCallback(TOOL_NAME, TOOL_DESCRIPTION, TOOL_RESULT);
    ToolContext toolContext = new ToolContext(singletonMap("caller", "test"));

    String result = testing.runWithSpan("parent", () -> callback.call(TOOL_INPUT, toolContext));
    assertThat(result).isEqualTo(TOOL_RESULT);

    assertSuccessTrace();
    assertSuccessMetric();
  }

  @Test
  void customForwardingWrapperProducesSingleSpanAndMetric() {
    ToolCallback delegate = new SimpleToolCallback(TOOL_NAME, TOOL_DESCRIPTION, TOOL_RESULT);
    ToolCallback wrapper =
        new ToolCallback() {
          @Override
          public ToolDefinition getToolDefinition() {
            return delegate.getToolDefinition();
          }

          @Override
          public String call(String toolInput) {
            return delegate.call(toolInput);
          }
        };

    String result = testing.runWithSpan("parent", () -> wrapper.call(TOOL_INPUT));
    assertThat(result).isEqualTo(TOOL_RESULT);

    assertSuccessTrace();
    assertSuccessMetric();
  }

  @Test
  void sameToolCalledAgainUnderNestedSpanRecordsSeparateSpansAndMetrics() {
    ToolCallback recursiveTool =
        new ToolCallback() {
          private final ToolDefinition def = definition(TOOL_NAME, TOOL_DESCRIPTION);

          @Override
          public ToolDefinition getToolDefinition() {
            return def;
          }

          @Override
          public String call(String toolInput) {
            if ("{\"depth\":0}".equals(toolInput)) {
              return testing.runWithSpan("nested-chat", () -> this.call("{\"depth\":1}"));
            }
            return TOOL_RESULT;
          }
        };

    String result = testing.runWithSpan("parent", () -> recursiveTool.call("{\"depth\":0}"));
    assertThat(result).isEqualTo(TOOL_RESULT);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasKind(INTERNAL).hasNoParent(),
            span ->
                span.hasName("execute_tool " + TOOL_NAME)
                    .hasKind(INTERNAL)
                    .hasParent(trace.getSpan(0))
                    .hasStatus(StatusData.unset()),
            span -> span.hasName("nested-chat").hasKind(INTERNAL).hasParent(trace.getSpan(1)),
            span ->
                span.hasName("execute_tool " + TOOL_NAME)
                    .hasKind(INTERNAL)
                    .hasParent(trace.getSpan(2))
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
                                .hasCount(2)
                                .hasAttributesSatisfyingExactly(
                                    equalTo(GEN_AI_TOOL_NAME, TOOL_NAME),
                                    equalTo(GEN_AI_TOOL_TYPE, "function"))))));
  }

  @Test
  void nestedDistinctToolsRecordSeparateSpansAndMetrics() {
    ToolCallback innerTool = new SimpleToolCallback("inner_tool", "Inner helper tool", "\"ok\"");
    ToolCallback outerTool =
        new ToolCallback() {
          private final ToolDefinition def = definition("outer_tool", "Outer orchestrator tool");

          @Override
          public ToolDefinition getToolDefinition() {
            return def;
          }

          @Override
          public String call(String toolInput) {
            return innerTool.call("{\"query\":\"nested\"}");
          }
        };

    String result = testing.runWithSpan("parent", () -> outerTool.call(TOOL_INPUT));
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

    testing.waitAndAssertMetrics(
        INSTRUMENTATION_NAME,
        "gen_ai.execute_tool.duration",
        metrics ->
            metrics.anySatisfy(metric ->
                assertThat(metric)
                    .hasUnit("s")
                    .hasHistogramSatisfying(histogram ->
                        histogram.hasPointsSatisfying(
                            point ->
                                point
                                    .hasCount(1)
                                    .hasAttributesSatisfyingExactly(
                                        equalTo(GEN_AI_TOOL_NAME, "outer_tool"),
                                        equalTo(GEN_AI_TOOL_TYPE, "function")),
                            point ->
                                point
                                    .hasCount(1)
                                    .hasAttributesSatisfyingExactly(
                                        equalTo(GEN_AI_TOOL_NAME, "inner_tool"),
                                        equalTo(GEN_AI_TOOL_TYPE, "function"))))));
  }

  @Test
  void getToolDefinitionFailureDoesNotBreakSubsequentToolCalls() {
    ToolCallback brokenDefinitionCallback =
        new ToolCallback() {
          @Override
          public ToolDefinition getToolDefinition() {
            throw new IllegalStateException("definition unavailable");
          }

          @Override
          public String call(String toolInput) {
            return TOOL_RESULT;
          }
        };
    assertThat(brokenDefinitionCallback.call(TOOL_INPUT)).isEqualTo(TOOL_RESULT);

    ToolCallback callback = new SimpleToolCallback(TOOL_NAME, TOOL_DESCRIPTION, TOOL_RESULT);
    String result = testing.runWithSpan("parent", () -> callback.call(TOOL_INPUT));
    assertThat(result).isEqualTo(TOOL_RESULT);

    assertSuccessTrace();
    assertSuccessMetric();
  }

  @Test
  void errorEmitsConfiguredExceptionSignal() {
    IllegalStateException error = new IllegalStateException("tool failed");
    ToolCallback callback = new FailingToolCallback(TOOL_NAME, TOOL_DESCRIPTION, error);

    assertThatThrownBy(() -> callback.call(TOOL_INPUT)).isSameAs(error);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("execute_tool " + TOOL_NAME)
                .hasKind(INTERNAL)
                .hasStatus(StatusData.error())
                .hasAttribute(ERROR_TYPE, error.getClass().getName())
                .hasException(emitExceptionAsSpanEvents() ? error : null)));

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
                                    equalTo(GEN_AI_TOOL_NAME, TOOL_NAME),
                                    equalTo(GEN_AI_TOOL_TYPE, "function"),
                                    equalTo(ERROR_TYPE, error.getClass().getName()))))));

    if (emitExceptionAsLogs()) {
      SpanContext spanContext = testing.waitForTraces(1).get(0).get(0).getSpanContext();
      testing.waitAndAssertLogRecords(log ->
          log.hasEventName("gen_ai.execute_tool.exception")
              .hasSeverity(Severity.WARN)
              .hasSpanContext(spanContext)
              .hasException(error));
    }
  }

  private static void assertSuccessTrace() {
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasKind(INTERNAL).hasNoParent(),
            span -> {
              span.hasName("execute_tool " + TOOL_NAME)
                  .hasKind(INTERNAL)
                  .hasParent(trace.getSpan(0))
                  .hasStatus(StatusData.unset());
              if (CAPTURE_MESSAGE_CONTENT) {
                span.hasAttributesSatisfyingExactly(
                    equalTo(GEN_AI_OPERATION_NAME, "execute_tool"),
                    equalTo(GEN_AI_TOOL_NAME, TOOL_NAME),
                    equalTo(GEN_AI_TOOL_DESCRIPTION, TOOL_DESCRIPTION),
                    equalTo(GEN_AI_TOOL_TYPE, "function"),
                    equalTo(
                        GEN_AI_TOOL_CALL_ARGUMENTS,
                        Value.of(KeyValue.of("location", Value.of("Paris")))),
                    equalTo(
                        GEN_AI_TOOL_CALL_RESULT,
                        Value.of(
                            KeyValue.of("temp", Value.of(57L)),
                            KeyValue.of("condition", Value.of("rainy")))));
              } else {
                span.hasAttributesSatisfyingExactly(
                    equalTo(GEN_AI_OPERATION_NAME, "execute_tool"),
                    equalTo(GEN_AI_TOOL_NAME, TOOL_NAME),
                    equalTo(GEN_AI_TOOL_DESCRIPTION, TOOL_DESCRIPTION),
                    equalTo(GEN_AI_TOOL_TYPE, "function"));
              }
            }));
  }

  private static void assertSuccessMetric() {
    testing.waitAndAssertMetrics(
        INSTRUMENTATION_NAME,
        "gen_ai.execute_tool.duration",
        metrics ->
            metrics.anySatisfy(metric ->
                assertThat(metric)
                    .hasDescription("The duration of a single tool execution.")
                    .hasUnit("s")
                    .hasHistogramSatisfying(histogram ->
                        histogram.hasPointsSatisfying(point ->
                            point
                                .hasCount(1)
                                .hasAttributesSatisfyingExactly(
                                    equalTo(GEN_AI_TOOL_NAME, TOOL_NAME),
                                    equalTo(GEN_AI_TOOL_TYPE, "function"))))));
  }

  private static ToolDefinition definition(String name, String description) {
    return ToolDefinition.builder()
        .name(name)
        .description(description)
        .inputSchema("{\"type\":\"object\"}")
        .build();
  }

  static class SimpleToolCallback implements ToolCallback {
    private final ToolDefinition definition;
    private final String result;

    SimpleToolCallback(String name, String description, String result) {
      this.definition = definition(name, description);
      this.result = result;
    }

    @Override
    public ToolDefinition getToolDefinition() {
      return definition;
    }

    @Override
    public String call(String toolInput) {
      return result;
    }
  }

  static class ContextAwareToolCallback implements ToolCallback {
    private final ToolDefinition definition;
    private final String result;

    ContextAwareToolCallback(String name, String description, String result) {
      this.definition = definition(name, description);
      this.result = result;
    }

    @Override
    public ToolDefinition getToolDefinition() {
      return definition;
    }

    @Override
    public String call(String toolInput) {
      return call(toolInput, null);
    }

    @Override
    public String call(String toolInput, @Nullable ToolContext toolContext) {
      return result;
    }
  }

  static class FailingToolCallback implements ToolCallback {
    private final ToolDefinition definition;
    private final RuntimeException error;

    FailingToolCallback(String name, String description, RuntimeException error) {
      this.definition = definition(name, description);
      this.error = error;
    }

    @Override
    public ToolDefinition getToolDefinition() {
      return definition;
    }

    @Override
    public String call(String toolInput) {
      throw error;
    }
  }
}
