/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.genai;

import static java.util.concurrent.TimeUnit.SECONDS;
import static java.util.logging.Level.FINE;

import com.google.auto.value.AutoValue;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.metrics.DoubleHistogram;
import io.opentelemetry.api.metrics.DoubleHistogramBuilder;
import io.opentelemetry.api.metrics.Meter;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.instrumentation.api.instrumenter.OperationListener;
import io.opentelemetry.instrumentation.api.instrumenter.OperationMetrics;
import io.opentelemetry.instrumentation.api.internal.OperationMetricsUtil;
import java.util.logging.Logger;

/**
 * {@link OperationListener} which records the {@code gen_ai.client.invoke_agent.duration} metric
 * for remote Generative AI agent invocations.
 */
public final class GenAiClientAgentMetrics implements OperationListener {

  private static final double NANOS_PER_S = SECONDS.toNanos(1);

  private static final ContextKey<State> GEN_AI_CLIENT_AGENT_METRICS_STATE =
      ContextKey.named("gen-ai-client-agent-metrics-state");

  private static final Logger logger = Logger.getLogger(GenAiClientAgentMetrics.class.getName());

  /**
   * Returns an {@link OperationMetrics} instance which can be used to enable recording of {@link
   * GenAiClientAgentMetrics}.
   *
   * @see
   *     io.opentelemetry.instrumentation.api.instrumenter.InstrumenterBuilder#addOperationMetrics(OperationMetrics)
   */
  public static OperationMetrics get() {
    return OperationMetricsUtil.create("gen_ai client agent", GenAiClientAgentMetrics::new);
  }

  private final DoubleHistogram invokeAgentDuration;

  private GenAiClientAgentMetrics(Meter meter) {
    DoubleHistogramBuilder durationBuilder =
        meter
            .histogramBuilder("gen_ai.client.invoke_agent.duration")
            .setUnit("s")
            .setDescription("GenAI client invoke agent operation duration.")
            .setExplicitBucketBoundariesAdvice(
                GenAiMetricsAdvice.CLIENT_OPERATION_DURATION_BUCKETS);
    GenAiMetricsAdvice.applyClientInvokeAgentDurationAdvice(durationBuilder);
    this.invokeAgentDuration = durationBuilder.build();
  }

  @Override
  public Context onStart(Context context, Attributes startAttributes, long startNanos) {
    return context.with(
        GEN_AI_CLIENT_AGENT_METRICS_STATE,
        new AutoValue_GenAiClientAgentMetrics_State(startAttributes, startNanos));
  }

  @Override
  public void onEnd(Context context, Attributes endAttributes, long endNanos) {
    State state = context.get(GEN_AI_CLIENT_AGENT_METRICS_STATE);
    if (state == null) {
      logger.log(
          FINE,
          "No state present when ending context {0}. Cannot record gen_ai client invoke_agent metrics.",
          context);
      return;
    }

    Attributes attributes = state.startAttributes().toBuilder().putAll(endAttributes).build();
    invokeAgentDuration.record(
        (endNanos - state.startTimeNanos()) / NANOS_PER_S, attributes, context);
  }

  @AutoValue
  abstract static class State {
    abstract Attributes startAttributes();

    abstract long startTimeNanos();
  }
}
