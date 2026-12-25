/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.dropwizardmetrics.v4_0;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.codahale.metrics.Gauge;
import com.codahale.metrics.MetricRegistry;
import com.codahale.metrics.MetricRegistryListener;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.metrics.DoubleGaugeBuilder;
import io.opentelemetry.api.metrics.Meter;
import io.opentelemetry.api.metrics.MeterBuilder;
import io.opentelemetry.api.metrics.MeterProvider;
import io.opentelemetry.api.metrics.ObservableDoubleGauge;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DropwizardMetricsAdapterTest {

  private static final String GAUGE_NAME = "test.gauge";

  private final MetricRegistry registry = spy(new MetricRegistry());
  private final DoubleGaugeBuilder gaugeBuilder = mock(DoubleGaugeBuilder.class);
  private final ObservableDoubleGauge handle = mock(ObservableDoubleGauge.class);
  private DropwizardMetricsAdapter adapter;

  @BeforeEach
  void setUp() {
    OpenTelemetry openTelemetry = mock(OpenTelemetry.class);
    MeterProvider meterProvider = mock(MeterProvider.class);
    MeterBuilder meterBuilder = mock(MeterBuilder.class, RETURNS_SELF);
    Meter meter = mock(Meter.class);
    when(openTelemetry.getMeterProvider()).thenReturn(meterProvider);
    when(meterProvider.meterBuilder(anyString())).thenReturn(meterBuilder);
    when(meterBuilder.build()).thenReturn(meter);
    when(meter.gaugeBuilder(GAUGE_NAME)).thenReturn(gaugeBuilder);
    adapter = new DropwizardMetricsAdapter(openTelemetry, registry);
  }

  @Test
  void closesHandleReturnedAfterRemoval() {
    registry.addListener(adapter);
    when(gaugeBuilder.buildWithCallback(any()))
        .thenAnswer(invocation -> {
          registry.remove(GAUGE_NAME);
          return handle;
        });

    registry.gauge(GAUGE_NAME, () -> () -> 42);

    verify(handle).close();
  }

  @Test
  void closesHandlePublishedDuringRemoval() throws InterruptedException {
    registry.addListener(adapter);
    CountDownLatch building = new CountDownLatch(1);
    CountDownLatch finishBuild = new CountDownLatch(1);
    when(gaugeBuilder.buildWithCallback(any()))
        .thenAnswer(invocation -> {
          building.countDown();
          assertThat(finishBuild.await(10, SECONDS)).isTrue();
          return handle;
        });

    CompletableFuture<Void> added =
        CompletableFuture.runAsync(() -> registry.gauge(GAUGE_NAME, () -> () -> 42));
    try {
      assertThat(building.await(10, SECONDS)).isTrue();
      // The removal has read the pending entry when it checks the registry.
      doAnswer(
              invocation -> {
                finishBuild.countDown();
                added.get(10, SECONDS);
                return invocation.callRealMethod();
              })
          .when(registry)
          .getMetrics();

      registry.remove(GAUGE_NAME);

      verify(handle).close();
    } finally {
      finishBuild.countDown();
    }
  }

  @Test
  void replacementClosesOldHandleAndSurvivesDelayedRemoval() {
    ObservableDoubleGauge replacement = mock(ObservableDoubleGauge.class);
    // Install the replacement before the adapter receives the old removal notification.
    registry.addListener(
        new MetricRegistryListener.Base() {
          @Override
          public void onGaugeRemoved(String name) {
            registry.removeListener(this);
            registry.gauge(name, () -> () -> 43);
          }
        });
    registry.addListener(adapter);
    when(gaugeBuilder.buildWithCallback(any())).thenReturn(handle, replacement);

    registry.gauge(GAUGE_NAME, () -> () -> 42);
    registry.remove(GAUGE_NAME);

    verify(handle).close();
    verify(replacement, never()).close();
    registry.remove(GAUGE_NAME);
    verify(replacement).close();
  }

  @Test
  void delayedAddDoesNotReplaceCurrentGauge() {
    Gauge<Integer> removed = () -> 42;
    registry.addListener(
        new MetricRegistryListener.Base() {
          @Override
          public void onGaugeAdded(String name, Gauge<?> gauge) {
            if (gauge == removed) {
              registry.remove(name);
              registry.gauge(name, () -> () -> 43);
            }
          }
        });
    registry.addListener(adapter);
    when(gaugeBuilder.buildWithCallback(any())).thenReturn(handle);

    registry.register(GAUGE_NAME, removed);

    verify(gaugeBuilder).buildWithCallback(any());
    verify(handle, never()).close();
  }
}
