/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.micrometer.v1_5;

import static io.opentelemetry.instrumentation.micrometer.v1_5.AbstractCounterTest.INSTRUMENTATION_NAME;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static java.util.Collections.singletonList;
import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Measurement;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Statistic;
import io.micrometer.core.instrument.TimeGauge;
import io.opentelemetry.instrumentation.micrometer.v1_5.internal.Internal;
import io.opentelemetry.instrumentation.micrometer.v1_5.internal.ObservableCallbackRegistrar;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class ObservableCallbackLifecycleTest {

  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @Test
  void directRegistrationPassesOriginalCallbackAndReturnsSdkHandle() {
    AutoCloseable handle = () -> {};
    Consumer<Object> callback = unused -> {};
    assertThat(
            ObservableCallbackRegistrar.direct()
                .register(
                    callback,
                    registeredCallback -> {
                      assertThat(registeredCallback).isSameAs(callback);
                      return handle;
                    }))
        .isSameAs(handle);
  }

  @Test
  void closePreservesExceptionBehavior() {
    RuntimeException unchecked = new RuntimeException("unchecked");
    Exception checked = new Exception("checked");
    AutoCloseable uncheckedHandle =
        () -> {
          throw unchecked;
        };
    AutoCloseable checkedHandle =
        () -> {
          throw checked;
        };

    assertThatThrownBy(() -> RemovableMeter.close(uncheckedHandle)).isSameAs(unchecked);
    assertThatThrownBy(() -> RemovableMeter.close(checkedHandle))
        .isInstanceOf(IllegalStateException.class)
        .hasCause(checked);
    assertThatThrownBy(() -> closeCustomMeter(uncheckedHandle))
        .isInstanceOf(IllegalStateException.class)
        .hasCause(unchecked);
    assertThatThrownBy(() -> closeCustomMeter(checkedHandle))
        .isInstanceOf(IllegalStateException.class)
        .hasCause(checked);
  }

  private static void closeCustomMeter(AutoCloseable handle) {
    OpenTelemetryMeterRegistryBuilder builder =
        OpenTelemetryMeterRegistry.builder(testing.getOpenTelemetry());
    Internal.setObservableCallbackRegistrar(
        builder,
        new ObservableCallbackRegistrar() {
          @Override
          public <T> AutoCloseable register(
              Consumer<T> callback, Function<Consumer<T>, AutoCloseable> buildWithCallback) {
            return handle;
          }
        });
    MeterRegistry registry = builder.build();
    Meter meter =
        Meter.builder(
                "test.custom.close",
                Meter.Type.OTHER,
                singletonList(new Measurement(() -> 42.0, Statistic.VALUE)))
            .register(registry);
    ((RemovableMeter) meter).onRemove();
  }

  @Test
  void closeDisabledStillExports() {
    OpenTelemetryMeterRegistryBuilder builder =
        OpenTelemetryMeterRegistry.builder(testing.getOpenTelemetry());
    Internal.setCloseDisabled(builder, true);
    MeterRegistry registry = builder.build();
    AtomicLong value = new AtomicLong(42);
    Gauge gauge =
        Gauge.builder("test.registry.shared", value, AtomicLong::doubleValue).register(registry);

    registry.close();
    testing.waitAndAssertMetrics(
        INSTRUMENTATION_NAME,
        metric ->
            metric
                .hasName("test.registry.shared")
                .hasDoubleGaugeSatisfying(
                    data -> data.hasPointsSatisfying(point -> point.hasValue(42))));

    registry.remove(gauge);
  }

  @Test
  void closeUnregistersCallbacksWhenMetersAreHidden() {
    OpenTelemetryMeterRegistryBuilder builder =
        OpenTelemetryMeterRegistry.builder(testing.getOpenTelemetry());
    Internal.setMetersHiddenFromSearch(builder, true);
    MeterRegistry registry = builder.build();
    AtomicLong value = new AtomicLong(42);
    Gauge.builder("test.registry.close", value, AtomicLong::doubleValue).register(registry);
    TimeGauge.builder("test.registry.time.close", value, MILLISECONDS, AtomicLong::doubleValue)
        .register(registry);

    testing.waitAndAssertMetrics(
        INSTRUMENTATION_NAME,
        metric ->
            metric
                .hasName("test.registry.close")
                .hasDoubleGaugeSatisfying(
                    gauge -> gauge.hasPointsSatisfying(point -> point.hasValue(42))));
    testing.waitAndAssertMetrics(
        INSTRUMENTATION_NAME,
        metric ->
            metric
                .hasName("test.registry.time.close")
                .hasUnit("seconds")
                .hasDoubleGaugeSatisfying(
                    gauge -> gauge.hasPointsSatisfying(point -> point.hasValue(0.042))));
    assertThat(registry.getMeters()).isEmpty();

    testing.clearData();
    registry.close();
    registry.close();
    assertThat(testing.metrics())
        .filteredOn(
            metric -> metric.getInstrumentationScopeInfo().getName().equals(INSTRUMENTATION_NAME))
        .isEmpty();
  }
}
