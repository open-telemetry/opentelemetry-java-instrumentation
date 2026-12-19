/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.micrometer.v1_5;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;

import io.micrometer.core.instrument.Metrics;
import io.opentelemetry.instrumentation.test.utils.GcUtils;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.lang.ref.WeakReference;
import java.net.URL;
import java.net.URLClassLoader;
import java.time.Duration;
import org.assertj.core.api.AbstractIterableAssert;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class MicrometerCallbackGcCloseTest {

  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.micrometer-1.5";

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void callbackDoesNotRetainBundledMicrometerClassLoader() throws Exception {
    String metricName = "test.micrometer.gc.close";
    WeakReference<ClassLoader> loaderReference = registerGaugeInDisposableApp(metricName);

    GcUtils.awaitGc(loaderReference, Duration.ofSeconds(10));
    assertThat(loaderReference.get()).isNull();

    testing.clearData();
    testing.waitAndAssertMetrics(INSTRUMENTATION_NAME, metricName, AbstractIterableAssert::isEmpty);
  }

  @Test
  void removingFunctionCounterReleasesCapturedObject() throws Exception {
    String metricName = "test.micrometer.function-counter.release";
    try (URLClassLoader appLoader = newAppClassLoader()) {
      Class<?> registrar = appLoader.loadClass(MicrometerTestApp.class.getName());
      Object[] registration;
      Thread thread = Thread.currentThread();
      ClassLoader originalContextClassLoader = thread.getContextClassLoader();
      try {
        thread.setContextClassLoader(null);
        registration =
            (Object[])
                registrar
                    .getMethod("registerFunctionCounter", String.class)
                    .invoke(null, metricName);
      } finally {
        thread.setContextClassLoader(originalContextClassLoader);
      }

      Object meter = registration[0];
      WeakReference<?> captured = (WeakReference<?>) registration[1];
      testing.waitAndAssertMetrics(
          INSTRUMENTATION_NAME,
          metric ->
              metric.hasName(metricName).hasDoubleSumPointsSatisfying(point -> point.hasValue(42)));
      assertThat(captured.get()).isNotNull();
      assertThat(registrar.getMethod("remove", Object.class).invoke(null, meter)).isSameAs(meter);

      GcUtils.awaitGc(captured, Duration.ofSeconds(10));
      assertThat(meter).isNotNull();
      assertThat(registrar.getClassLoader()).isSameAs(appLoader);
      assertThat(appLoader.loadClass("io.micrometer.core.instrument.Metrics").getClassLoader())
          .isSameAs(appLoader);

      testing.clearData();
      testing.waitAndAssertMetrics(
          INSTRUMENTATION_NAME, metricName, AbstractIterableAssert::isEmpty);
    }
  }

  private static WeakReference<ClassLoader> registerGaugeInDisposableApp(String metricName)
      throws Exception {
    try (URLClassLoader appLoader = newAppClassLoader()) {
      Class<?> registrar = appLoader.loadClass(MicrometerTestApp.class.getName());
      assertThat(registrar.getClassLoader()).isSameAs(appLoader);
      assertThat(
              Class.forName("io.micrometer.core.instrument.Metrics", false, appLoader)
                  .getClassLoader())
          .isSameAs(appLoader);

      Thread thread = Thread.currentThread();
      ClassLoader originalContextClassLoader = thread.getContextClassLoader();
      try {
        thread.setContextClassLoader(null);
        registrar.getMethod("registerGlobalGauge", String.class).invoke(null, metricName);
      } finally {
        thread.setContextClassLoader(originalContextClassLoader);
      }

      GcUtils.awaitGc(Duration.ofSeconds(10));
      testing.clearData();
      testing.waitAndAssertMetrics(
          INSTRUMENTATION_NAME,
          metric ->
              metric
                  .hasName(metricName)
                  .hasDoubleGaugeSatisfying(
                      gauge -> gauge.hasPointsSatisfying(point -> point.hasValue(42))));

      return new WeakReference<>(appLoader);
    }
  }

  private static URLClassLoader newAppClassLoader() {
    URL micrometerJar = Metrics.class.getProtectionDomain().getCodeSource().getLocation();
    URL testClasses = MicrometerTestApp.class.getProtectionDomain().getCodeSource().getLocation();
    return new ChildFirstAppClassLoader(
        new URL[] {micrometerJar, testClasses},
        MicrometerCallbackGcCloseTest.class.getClassLoader());
  }

  private static class ChildFirstAppClassLoader extends URLClassLoader {

    ChildFirstAppClassLoader(URL[] urls, ClassLoader parent) {
      super(urls, parent);
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
      synchronized (getClassLoadingLock(name)) {
        Class<?> loaded = findLoadedClass(name);
        if (loaded != null) {
          return loaded;
        }
        if (name.startsWith("io.micrometer.") || name.equals(MicrometerTestApp.class.getName())) {
          try {
            Class<?> type = findClass(name);
            if (resolve) {
              resolveClass(type);
            }
            return type;
          } catch (ClassNotFoundException ignored) {
            // fall through to parent
          }
        }
        return super.loadClass(name, resolve);
      }
    }
  }
}
