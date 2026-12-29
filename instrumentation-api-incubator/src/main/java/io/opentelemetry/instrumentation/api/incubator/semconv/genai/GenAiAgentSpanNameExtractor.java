/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.genai;

import static java.util.Objects.requireNonNull;

import io.opentelemetry.instrumentation.api.instrumenter.SpanNameExtractor;

/** A {@link SpanNameExtractor} for GenAI agent operations. */
public final class GenAiAgentSpanNameExtractor<REQUEST> implements SpanNameExtractor<REQUEST> {

  /**
   * Returns a {@link SpanNameExtractor} that constructs the span name as {@code
   * <gen_ai.operation.name> <gen_ai.agent.name>}, falling back to {@code <gen_ai.operation.name>}
   * when the agent name is unavailable.
   */
  public static <REQUEST> SpanNameExtractor<REQUEST> create(
      GenAiAgentAttributesGetter<REQUEST, ?> attributesGetter) {
    return new GenAiAgentSpanNameExtractor<>(requireNonNull(attributesGetter, "attributesGetter"));
  }

  private final GenAiAgentAttributesGetter<REQUEST, ?> getter;

  private GenAiAgentSpanNameExtractor(GenAiAgentAttributesGetter<REQUEST, ?> getter) {
    this.getter = getter;
  }

  @Override
  public String extract(REQUEST request) {
    String operation = getter.getOperationName(request);
    String agentName = getter.getAgentName(request);
    if (agentName == null || agentName.isEmpty()) {
      return operation;
    }
    return operation + ' ' + agentName;
  }
}
