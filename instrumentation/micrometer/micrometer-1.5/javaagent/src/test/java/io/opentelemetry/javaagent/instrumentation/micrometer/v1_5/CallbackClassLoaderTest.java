/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.micrometer.v1_5;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;

import io.micrometer.core.instrument.Metrics;
import io.opentelemetry.instrumentation.test.utils.GcUtils;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import java.lang.ref.WeakReference;
import java.net.URL;
import java.net.URLClassLoader;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class CallbackClassLoaderTest {

  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.micrometer-1.5";

  @RegisterExtension
  static final AgentInstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void callbacksDoNotRetainApplicationClassLoader() throws Exception {
    WeakReference<ClassLoader> reference = registerAndRelease();

    GcUtils.awaitGc(reference, Duration.ofSeconds(10));
    assertThat(reference.get()).isNull();

    testing.clearData();
    assertThat(testing.metrics())
        .filteredOn(metric -> metric.getName().startsWith("isolated."))
        .isEmpty();
  }

  private WeakReference<ClassLoader> registerAndRelease() throws Exception {
    URL micrometer = Metrics.class.getProtectionDomain().getCodeSource().getLocation();
    URL fixtures = IsolatedMeterRegistrar.class.getProtectionDomain().getCodeSource().getLocation();
    try (URLClassLoader loader =
        new MicrometerClassLoader(
            new URL[] {micrometer, fixtures}, getClass().getClassLoader())) {
      Class<?> registrar = loader.loadClass(IsolatedMeterRegistrar.class.getName());
      assertThat(registrar.getClassLoader()).isSameAs(loader);
      registrar.getMethod("register").invoke(null);

      // The registry must anchor callbacks even when only weak SDK wrappers refer to them.
      GcUtils.awaitGc(Duration.ofSeconds(10));
      testing.waitAndAssertMetrics(
          INSTRUMENTATION_NAME,
          "isolated.gauge",
          metrics ->
              metrics.satisfiesExactly(
                  metric ->
                      assertThat(metric)
                          .hasDoubleGaugeSatisfying(
                              gauge -> gauge.hasPointsSatisfying(point -> point.hasValue(42)))));
      testing.waitAndAssertMetrics(
          INSTRUMENTATION_NAME,
          "isolated.time",
          metrics ->
              metrics.satisfiesExactly(
                  metric ->
                      assertThat(metric)
                          .hasDoubleGaugeSatisfying(
                              gauge -> gauge.hasPointsSatisfying(point -> point.hasValue(42)))));
      testing.waitAndAssertMetrics(
          INSTRUMENTATION_NAME,
          "isolated.counter",
          metrics ->
              metrics.satisfiesExactly(
                  metric ->
                      assertThat(metric)
                          .hasDoubleSumSatisfying(
                              sum -> sum.hasPointsSatisfying(point -> point.hasValue(42)))));
      testing.waitAndAssertMetrics(
          INSTRUMENTATION_NAME,
          "isolated.timer.count",
          metrics ->
              metrics.satisfiesExactly(
                  metric ->
                      assertThat(metric)
                          .hasLongSumSatisfying(
                              sum -> sum.hasPointsSatisfying(point -> point.hasValue(42)))));
      testing.waitAndAssertMetrics(
          INSTRUMENTATION_NAME,
          "isolated.timer.sum",
          metrics ->
              metrics.satisfiesExactly(
                  metric ->
                      assertThat(metric)
                          .hasDoubleSumSatisfying(
                              sum -> sum.hasPointsSatisfying(point -> point.hasValue(42)))));
      testing.waitAndAssertMetrics(
          INSTRUMENTATION_NAME,
          "isolated.long_task.active",
          metrics ->
              metrics.satisfiesExactly(
                  metric ->
                      assertThat(metric)
                          .hasLongSumSatisfying(
                              sum -> sum.hasPointsSatisfying(point -> point.hasValue(1)))));
      testing.waitAndAssertMetrics(
          INSTRUMENTATION_NAME,
          "isolated.long_task.duration",
          metrics ->
              metrics.satisfiesExactly(
                  metric ->
                      assertThat(metric)
                          .hasDoubleSumPointsSatisfying(
                              point ->
                                  point.satisfies(
                                      pointData ->
                                          assertThat(pointData.getValue()).isPositive()))));
      testing.waitAndAssertMetrics(
          INSTRUMENTATION_NAME,
          "isolated.custom.value",
          metrics ->
              metrics.satisfiesExactly(
                  metric ->
                      assertThat(metric)
                          .hasDoubleGaugeSatisfying(
                              gauge -> gauge.hasPointsSatisfying(point -> point.hasValue(42)))));
      return new WeakReference<>(loader);
    }
  }

  private static final class MicrometerClassLoader extends URLClassLoader {

    MicrometerClassLoader(URL[] urls, ClassLoader parent) {
      super(urls, parent);
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
      synchronized (getClassLoadingLock(name)) {
        Class<?> loaded = findLoadedClass(name);
        if (loaded == null) {
          if (name.startsWith("io.micrometer.core.")
              || name.equals(IsolatedMeterRegistrar.class.getName())) {
            loaded = findClass(name);
          } else {
            loaded = super.loadClass(name, false);
          }
        }
        if (resolve) {
          resolveClass(loaded);
        }
        return loaded;
      }
    }
  }
}
