/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.dropwizardmetrics.v4_0;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.metrics.DoubleGaugeBuilder;
import io.opentelemetry.api.metrics.Meter;
import io.opentelemetry.api.metrics.MeterBuilder;
import io.opentelemetry.api.metrics.MeterProvider;
import io.opentelemetry.api.metrics.ObservableDoubleGauge;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DropwizardMetricsAdapterTest {

  private final DoubleGaugeBuilder gaugeBuilder = mock(DoubleGaugeBuilder.class);
  private final ObservableDoubleGauge gauge = mock(ObservableDoubleGauge.class);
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
    when(meter.gaugeBuilder("test.gauge")).thenReturn(gaugeBuilder);
    adapter = new DropwizardMetricsAdapter(openTelemetry);
  }

  @Test
  void removalClosesRegisteredGaugeOnce() {
    when(gaugeBuilder.buildWithCallback(any())).thenReturn(gauge);

    adapter.onGaugeAdded("test.gauge", () -> 42);
    verify(gauge, never()).close();
    adapter.onGaugeRemoved("test.gauge");
    adapter.onGaugeRemoved("test.gauge");

    verify(gauge).close();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void cleanupClosesGaugeReturnedAfterRemovalOrReplacement(boolean replace) {
    ObservableDoubleGauge replacement = mock(ObservableDoubleGauge.class);
    when(gaugeBuilder.buildWithCallback(any()))
        .thenAnswer(
            invocation -> {
              if (replace) {
                adapter.onGaugeAdded("test.gauge", () -> 43);
              } else {
                adapter.onGaugeRemoved("test.gauge");
              }
              return gauge;
            })
        .thenReturn(replacement);

    adapter.onGaugeAdded("test.gauge", () -> 42);

    verify(gauge).close();
    verify(replacement, never()).close();
    adapter.onGaugeRemoved("test.gauge");
    adapter.onGaugeRemoved("test.gauge");
    verify(gauge).close();
    if (replace) {
      verify(replacement).close();
    }
  }

  @Test
  void failedRegistrationDoesNotRemoveReplacement() {
    IllegalStateException failure = new IllegalStateException("registration failed");
    when(gaugeBuilder.buildWithCallback(any()))
        .thenAnswer(
            invocation -> {
              adapter.onGaugeAdded("test.gauge", () -> 43);
              throw failure;
            })
        .thenReturn(gauge);

    assertThatThrownBy(() -> adapter.onGaugeAdded("test.gauge", () -> 42)).isSameAs(failure);

    verify(gauge, never()).close();
    adapter.onGaugeRemoved("test.gauge");
    verify(gauge).close();
  }
}
