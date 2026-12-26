/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.genai;

import static io.opentelemetry.api.common.AttributeKey.longKey;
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

class GenAiRetrievalMetricsTest {

  private static final AttributeKey<String> GEN_AI_OPERATION_NAME =
      stringKey("gen_ai.operation.name");
  private static final AttributeKey<Long> GEN_AI_RETRIEVAL_TOP_K =
      longKey("gen_ai.retrieval.top_k");

  @RegisterExtension final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  @Test
  void collectsMetrics() {
    InMemoryMetricReader metricReader = InMemoryMetricReader.create();
    SdkMeterProvider meterProvider =
        SdkMeterProvider.builder().registerMetricReader(metricReader).build();
    cleanup.deferCleanup(meterProvider);
    OperationListener listener = GenAiRetrievalMetrics.get().create(meterProvider.get("test"));

    Context context =
        listener.onStart(
            Context.root(),
            Attributes.builder()
                .put(GEN_AI_OPERATION_NAME, "retrieval")
                .put(GEN_AI_RETRIEVAL_TOP_K, 5L)
                .build(),
            0);
    listener.onEnd(
        context,
        Attributes.builder().put(ERROR_TYPE, "java.lang.IllegalStateException").build(),
        SECONDS.toNanos(2));

    // gen_ai.retrieval.top_k is removed by the attributes advice
    assertThat(metricReader.collectAllMetrics())
        .satisfiesExactlyInAnyOrder(metric ->
            assertThat(metric)
                .hasName("gen_ai.retrieval.duration")
                .hasDescription("The duration of a retrieval operation.")
                .hasUnit("s")
                .hasHistogramPointsSatisfying(point ->
                    point
                        .hasCount(1)
                        .hasSum(2)
                        .hasBucketBoundaries(
                            0.01, 0.02, 0.04, 0.08, 0.16, 0.32, 0.64, 1.28, 2.56, 5.12, 10.24,
                            20.48, 40.96, 81.92)
                        .hasAttributesSatisfyingExactly(
                            equalTo(GEN_AI_OPERATION_NAME, "retrieval"),
                            equalTo(ERROR_TYPE, "java.lang.IllegalStateException"))));
  }
}
