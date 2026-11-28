/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.micrometer.v1_5;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.TimeGauge;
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
  void callbackDoesNotRetainDelegatedMicrometerClassLoaders() throws Exception {
    String metricName = "test.micrometer.gc.close";
    LoaderReferences loaderReferences = registerGaugeInDisposableMicrometer(metricName);

    GcUtils.awaitGc(loaderReferences.pluginLoader, Duration.ofSeconds(10));
    GcUtils.awaitGc(loaderReferences.micrometerLoader, Duration.ofSeconds(10));
    assertThat(loaderReferences.pluginLoader.get()).isNull();
    assertThat(loaderReferences.micrometerLoader.get()).isNull();

    testing.clearData();
    testing.waitAndAssertMetrics(INSTRUMENTATION_NAME, metricName, AbstractIterableAssert::isEmpty);
  }

  @Test
  void callbackDoesNotRetainPluginWhenMicrometerStaysLoaded() throws Exception {
    assertPluginCollected("registerGauge", "test.micrometer.shared.gc.close", false);
  }

  @Test
  void timeGaugeCallbackDoesNotRetainPluginWhenMicrometerStaysLoaded() throws Exception {
    assertPluginCollected("registerTimeGauge", "test.micrometer.shared.time-gauge.gc.close", true);
  }

  @Test
  void supplierGaugeCallbackDoesNotRetainPluginWhenMicrometerStaysLoaded() throws Exception {
    assertPluginCollected(
        "registerSupplierGauge", "test.micrometer.shared.supplier-gauge.gc.close", false);
  }

  @Test
  void strongGaugeCallbackDoesNotRetainPluginWhenMicrometerStaysLoaded() throws Exception {
    assertPluginCollected(
        "registerStrongGauge", "test.micrometer.shared.strong-gauge.gc.close", false);
  }

  @Test
  void strongTimeGaugeCallbackDoesNotRetainPluginWhenMicrometerStaysLoaded() throws Exception {
    try {
      TimeGauge.Builder.class.getMethod("strongReference", boolean.class);
    } catch (NoSuchMethodException e) {
      assumeTrue(false, "TimeGauge strong references are not supported");
    }
    assertPluginCollected(
        "registerStrongTimeGauge", "test.micrometer.shared.strong-time-gauge.gc.close", true);
  }

  private static void assertPluginCollected(String method, String metricName, boolean timeGauge)
      throws Exception {
    try (URLClassLoader micrometerLoader = newMicrometerClassLoader()) {
      WeakReference<ClassLoader> pluginLoader =
          registerAndAssert(method, metricName, micrometerLoader, timeGauge);

      GcUtils.awaitGc(pluginLoader, Duration.ofSeconds(10));
      assertThat(
              micrometerLoader.loadClass("io.micrometer.core.instrument.Metrics").getClassLoader())
          .isSameAs(micrometerLoader);

      testing.clearData();
      testing.waitAndAssertMetrics(
          INSTRUMENTATION_NAME, metricName, AbstractIterableAssert::isEmpty);
    }
  }

  @Test
  void removingFunctionCounterReleasesCapturedObject() throws Exception {
    String metricName = "test.micrometer.function-counter.release";
    URL testClasses = GaugeRegistrar.class.getProtectionDomain().getCodeSource().getLocation();
    try (URLClassLoader micrometerLoader = newMicrometerClassLoader();
        URLClassLoader pluginLoader =
            new ChildFirstGaugeClassLoader(new URL[] {testClasses}, micrometerLoader)) {
      Class<?> registrar = pluginLoader.loadClass(GaugeRegistrar.class.getName());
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
      assertThat(registrar.getClassLoader()).isSameAs(pluginLoader);
      assertThat(
              micrometerLoader.loadClass("io.micrometer.core.instrument.Metrics").getClassLoader())
          .isSameAs(micrometerLoader);

      testing.clearData();
      testing.waitAndAssertMetrics(
          INSTRUMENTATION_NAME, metricName, AbstractIterableAssert::isEmpty);
    }
  }

  private static LoaderReferences registerGaugeInDisposableMicrometer(String metricName)
      throws Exception {
    try (URLClassLoader micrometerLoader = newMicrometerClassLoader()) {
      return new LoaderReferences(
          new WeakReference<>(micrometerLoader),
          registerAndAssert("registerGlobalGauge", metricName, micrometerLoader, false));
    }
  }

  private static URLClassLoader newMicrometerClassLoader() {
    URL micrometerJar = Metrics.class.getProtectionDomain().getCodeSource().getLocation();
    return new ChildFirstMicrometerClassLoader(
        new URL[] {micrometerJar}, MicrometerCallbackGcCloseTest.class.getClassLoader());
  }

  private static WeakReference<ClassLoader> registerAndAssert(
      String method, String metricName, ClassLoader micrometerLoader, boolean timeGauge)
      throws Exception {
    URL testClasses = GaugeRegistrar.class.getProtectionDomain().getCodeSource().getLocation();
    try (URLClassLoader pluginLoader =
        new ChildFirstGaugeClassLoader(new URL[] {testClasses}, micrometerLoader)) {
      Class<?> registrar = pluginLoader.loadClass(GaugeRegistrar.class.getName());
      assertThat(registrar.getClassLoader()).isSameAs(pluginLoader);
      assertThat(
              Class.forName("io.micrometer.core.instrument.Metrics", false, pluginLoader)
                  .getClassLoader())
          .isSameAs(micrometerLoader);

      Thread thread = Thread.currentThread();
      ClassLoader originalContextClassLoader = thread.getContextClassLoader();
      try {
        thread.setContextClassLoader(null);
        registrar.getMethod(method, String.class).invoke(null, metricName);
      } finally {
        thread.setContextClassLoader(originalContextClassLoader);
      }

      if (timeGauge) {
        testing.waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            metric ->
                metric
                    .hasName(metricName)
                    .hasUnit("seconds")
                    .hasDoubleGaugeSatisfying(
                        gauge -> gauge.hasPointsSatisfying(point -> point.hasValue(0.042))));
      } else {
        testing.waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            metric ->
                metric
                    .hasName(metricName)
                    .hasDoubleGaugeSatisfying(
                        gauge -> gauge.hasPointsSatisfying(point -> point.hasValue(42))));
      }

      return new WeakReference<>(pluginLoader);
    }
  }

  private static final class LoaderReferences {

    private final WeakReference<ClassLoader> micrometerLoader;
    private final WeakReference<ClassLoader> pluginLoader;

    private LoaderReferences(
        WeakReference<ClassLoader> micrometerLoader, WeakReference<ClassLoader> pluginLoader) {
      this.micrometerLoader = micrometerLoader;
      this.pluginLoader = pluginLoader;
    }
  }

  private static class ChildFirstMicrometerClassLoader extends URLClassLoader {

    ChildFirstMicrometerClassLoader(URL[] urls, ClassLoader parent) {
      super(urls, parent);
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
      synchronized (getClassLoadingLock(name)) {
        Class<?> loaded = findLoadedClass(name);
        if (loaded != null) {
          return loaded;
        }
        if (name.startsWith("io.micrometer.")) {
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

  private static class ChildFirstGaugeClassLoader extends URLClassLoader {

    ChildFirstGaugeClassLoader(URL[] urls, ClassLoader parent) {
      super(urls, parent);
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
      synchronized (getClassLoadingLock(name)) {
        Class<?> loaded = findLoadedClass(name);
        if (loaded != null) {
          return loaded;
        }
        if (name.equals(GaugeRegistrar.class.getName())) {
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
