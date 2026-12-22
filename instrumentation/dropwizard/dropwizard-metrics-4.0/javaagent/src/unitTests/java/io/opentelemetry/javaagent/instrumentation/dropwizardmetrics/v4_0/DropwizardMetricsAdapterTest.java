/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.dropwizardmetrics.v4_0;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DropwizardMetricsAdapterTest {

  private static final String GAUGE_NAME = "test.gauge";

  private final MetricRegistry registry = new MetricRegistry();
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
  void replacementClosesOldHandleAndSurvivesDelayedRemoval() {
    ObservableDoubleGauge replacement = mock(ObservableDoubleGauge.class);
    CountDownLatch removedFromRegistry = new CountDownLatch(1);
    CountDownLatch replacementRegistering = new CountDownLatch(1);
    MetricRegistryListener barrier = mock(MetricRegistryListener.class);
    // Delay notification to the adapter after the old gauge has left the registry.
    doAnswer(
            invocation -> {
              removedFromRegistry.countDown();
              assertThat(replacementRegistering.await(10, SECONDS)).isTrue();
              return null;
            })
        .when(barrier)
        .onGaugeRemoved(GAUGE_NAME);
    registry.addListener(barrier);
    registry.addListener(adapter);

    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      FutureTask<Boolean> removal = new FutureTask<>(() -> registry.remove(GAUGE_NAME));
      when(gaugeBuilder.buildWithCallback(any()))
          .thenAnswer(invocation -> {
            executor.execute(removal);
            assertThat(removedFromRegistry.await(10, SECONDS)).isTrue();
            registry.gauge(GAUGE_NAME, () -> () -> 43);
            return handle;
          })
          .thenAnswer(invocation -> {
            replacementRegistering.countDown();
            assertThat(removal.get(10, SECONDS)).isTrue();
            return replacement;
          });

      registry.gauge(GAUGE_NAME, () -> () -> 42);
    } finally {
      executor.shutdownNow();
    }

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

  @Test
  void failedRegistrationDoesNotRemoveReplacement() {
    registry.addListener(adapter);
    IllegalStateException failure = new IllegalStateException("registration failed");
    when(gaugeBuilder.buildWithCallback(any()))
        .thenAnswer(invocation -> {
          registry.remove(GAUGE_NAME);
          registry.gauge(GAUGE_NAME, () -> () -> 43);
          throw failure;
        })
        .thenReturn(handle);

    assertThatThrownBy(() -> registry.gauge(GAUGE_NAME, () -> () -> 42)).isSameAs(failure);

    verify(handle, never()).close();
    registry.remove(GAUGE_NAME);
    verify(handle).close();
  }
}
