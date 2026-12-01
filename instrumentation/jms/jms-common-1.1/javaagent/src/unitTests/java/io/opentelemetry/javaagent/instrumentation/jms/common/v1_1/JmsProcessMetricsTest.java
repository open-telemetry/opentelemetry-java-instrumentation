/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jms.common.v1_1;

import static io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingOperationType.PROCESS;
import static io.opentelemetry.instrumentation.api.incubator.semconv.messaging.internal.MessagingTelemetrySignal.PROCESS_DURATION;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_DESTINATION_NAME;
import static java.util.concurrent.TimeUnit.SECONDS;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingProcessMetrics;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.internal.MessagingTelemetryState;
import io.opentelemetry.instrumentation.api.instrumenter.OperationListener;
import io.opentelemetry.sdk.metrics.SdkMeterProvider;
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricReader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JmsProcessMetricsTest {

  private static final ContextKey<String> APPLICATION_KEY = ContextKey.named("application-key");

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void recordsDurationWithoutAmbientProcessMetricState(boolean alreadyRecorded) {
    RecordingListener duration = new RecordingListener();
    OperationListener listener = JmsProcessMetrics.create(duration);
    Context ambientContext = Context.root().with(APPLICATION_KEY, "application-value");
    if (alreadyRecorded) {
      ambientContext = MessagingTelemetryState.add(ambientContext, PROCESS, PROCESS_DURATION);
    }
    Attributes startAttributes = Attributes.builder().put("start", "value").build();
    Attributes endAttributes = Attributes.builder().put("end", "value").build();

    Context context = listener.onStart(ambientContext, startAttributes, 10);
    listener.onEnd(context, endAttributes, 20);

    assertThat(MessagingTelemetryState.contains(duration.startContext, PROCESS, PROCESS_DURATION))
        .isFalse();
    assertThat(MessagingTelemetryState.contains(context, PROCESS, PROCESS_DURATION)).isTrue();
    assertThat(duration.recordings).isEqualTo(1);
    assertThat(context.get(APPLICATION_KEY)).isEqualTo("application-value");
  }

  @Test
  void delegatedFallbackDoesNotDuplicateIndependentCallbackDurations() {
    InMemoryMetricReader metricReader = InMemoryMetricReader.createDelta();
    try (SdkMeterProvider meterProvider =
        SdkMeterProvider.builder().registerMetricReader(metricReader).build()) {
      OperationListener listener = JmsProcessMetrics.create().create(meterProvider.get("jms"));
      OperationListener fallback = MessagingProcessMetrics.get().create(meterProvider.get("camel"));
      Attributes attributes = Attributes.of(MESSAGING_DESTINATION_NAME, "queue");

      Context outer = listener.onStart(Context.root(), attributes, nanos(10));
      Context outerFallback =
          fallback.onStart(MessagingTelemetryState.enable(outer), attributes, nanos(11));
      Context nested = listener.onStart(outer, attributes, nanos(12));
      Context nestedFallback =
          fallback.onStart(MessagingTelemetryState.enable(nested), attributes, nanos(13));
      fallback.onEnd(nestedFallback, Attributes.empty(), nanos(14));
      listener.onEnd(nested, Attributes.empty(), nanos(15));
      fallback.onEnd(outerFallback, Attributes.empty(), nanos(16));
      listener.onEnd(outer, Attributes.empty(), nanos(20));

      Context retry = listener.onStart(Context.root(), attributes, nanos(30));
      Context retryFallback =
          fallback.onStart(MessagingTelemetryState.enable(retry), attributes, nanos(31));
      fallback.onEnd(retryFallback, Attributes.empty(), nanos(39));
      listener.onEnd(retry, Attributes.empty(), nanos(40));

      assertThat(metricReader.collectAllMetrics())
          .singleElement()
          .satisfies(metric -> {
            assertThat(metric.getInstrumentationScopeInfo().getName()).isEqualTo("jms");
            assertThat(metric)
                .hasName("messaging.process.duration")
                .hasHistogramPointsSatisfying(point ->
                    point.hasCount(3).hasSum(23).hasAttributes(attributes));
          });
    }
  }

  private static long nanos(int seconds) {
    return SECONDS.toNanos(seconds);
  }

  private static final class RecordingListener implements OperationListener {
    private Context startContext;
    private int recordings;

    @Override
    public Context onStart(Context context, Attributes startAttributes, long startNanos) {
      startContext = context;
      return context;
    }

    @Override
    public void onEnd(Context context, Attributes endAttributes, long endNanos) {
      recordings++;
    }
  }
}
