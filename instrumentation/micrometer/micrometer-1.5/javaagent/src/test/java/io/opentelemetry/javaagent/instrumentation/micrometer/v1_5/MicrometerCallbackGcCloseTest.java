/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.micrometer.v1_5;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.micrometer.core.instrument.Meter;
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
  void callbackDoesNotRetainBundledMicrometerClassLoader() throws Exception {
    String metricName = "test.micrometer.gc.close";
    WeakReference<ClassLoader> loaderReference = registerGaugeInDisposableApp(metricName);

    GcUtils.awaitGc(loaderReference, Duration.ofSeconds(10));
    assertThat(loaderReference.get()).isNull();

    testing.clearData();
    testing.waitAndAssertMetrics(INSTRUMENTATION_NAME, metricName, AbstractIterableAssert::isEmpty);
  }

  @Test
  void callbackDoesNotRetainPluginWhenMicrometerStaysLoaded() throws Exception {
    assertPluginCollected("registerGauge", "test.micrometer.shared.gc.close", false);
  }

  @Test
  void callbackDoesNotRetainPluginThatDelegatesToSiblingMicrometerLoader() throws Exception {
    String metricName = "test.micrometer.sibling.gc.close";
    try (URLClassLoader micrometerLoader = newMicrometerClassLoader()) {
      WeakReference<ClassLoader> pluginLoader =
          registerGaugeInPlugin(
              "registerGauge", metricName, micrometerLoader, micrometerLoader.getParent(), false);
      assertCollectedAndStoppedReporting(metricName, pluginLoader, micrometerLoader);
    }
  }

  @Test
  void timeGaugeDoesNotRetainPluginWhenMicrometerStaysLoaded() throws Exception {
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
    } catch (NoSuchMethodException ignored) {
      assumeTrue(false, "TimeGauge strong references are not supported");
    }
    assertPluginCollected(
        "registerStrongTimeGauge", "test.micrometer.shared.strong-time-gauge.gc.close", true);
  }

  private static void assertPluginCollected(String method, String metricName, boolean timeGauge)
      throws Exception {
    try (URLClassLoader micrometerLoader = newMicrometerClassLoader()) {
      WeakReference<ClassLoader> pluginLoader =
          registerGaugeInPlugin(method, metricName, micrometerLoader, micrometerLoader, timeGauge);
      assertCollectedAndStoppedReporting(metricName, pluginLoader, micrometerLoader);
    }
  }

  private static void assertCollectedAndStoppedReporting(
      String metricName, WeakReference<ClassLoader> pluginLoader, ClassLoader micrometerLoader)
      throws Exception {
    GcUtils.awaitGc(pluginLoader, Duration.ofSeconds(10));
    assertThat(pluginLoader.get()).isNull();

    testing.clearData();
    testing.waitAndAssertMetrics(INSTRUMENTATION_NAME, metricName, AbstractIterableAssert::isEmpty);
    assertThat(micrometerLoader.loadClass(Meter.Id.class.getName()).getClassLoader())
        .isSameAs(micrometerLoader);
  }

  private static WeakReference<ClassLoader> registerGaugeInPlugin(
      String method,
      String metricName,
      ClassLoader micrometerLoader,
      ClassLoader pluginParent,
      boolean timeGauge)
      throws Exception {
    URL testClasses = MicrometerTestApp.class.getProtectionDomain().getCodeSource().getLocation();
    try (URLClassLoader pluginLoader =
        new ChildFirstAppClassLoader(new URL[] {testClasses}, pluginParent, micrometerLoader)) {
      Class<?> app = pluginLoader.loadClass(MicrometerTestApp.class.getName());
      assertThat(app.getClassLoader()).isSameAs(pluginLoader);
      assertThat(pluginLoader.getParent()).isSameAs(pluginParent);
      String ownerName = Meter.Id.class.getName();
      Class<?> owner = micrometerLoader.loadClass(ownerName);
      assertThat(owner.getClassLoader()).isSameAs(micrometerLoader);
      assertThat(Class.forName(ownerName, false, pluginLoader)).isSameAs(owner);

      registerGaugeAndAssert(method, metricName, app, timeGauge);
      return new WeakReference<>(pluginLoader);
    }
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

      registerGaugeAndAssert("registerGlobalGauge", metricName, registrar, false);
      return new WeakReference<>(appLoader);
    }
  }

  private static void registerGaugeAndAssert(
      String method, String metricName, Class<?> app, boolean timeGauge) throws Exception {
    Thread thread = Thread.currentThread();
    ClassLoader originalContextClassLoader = thread.getContextClassLoader();
    try {
      thread.setContextClassLoader(null);
      app.getMethod(method, String.class).invoke(null, metricName);
    } finally {
      thread.setContextClassLoader(originalContextClassLoader);
    }

    GcUtils.awaitGc(Duration.ofSeconds(10));
    testing.clearData();
    testing.waitAndAssertMetrics(
        INSTRUMENTATION_NAME,
        metric -> {
          metric.hasName(metricName);
          if (timeGauge) {
            metric.hasUnit("seconds");
          }
          metric.hasDoubleGaugeSatisfying(
              gauge -> gauge.hasPointsSatisfying(point -> point.hasValue(timeGauge ? 0.042 : 42)));
        });
  }

  private static URLClassLoader newAppClassLoader() {
    URL micrometerJar = Metrics.class.getProtectionDomain().getCodeSource().getLocation();
    URL testClasses = MicrometerTestApp.class.getProtectionDomain().getCodeSource().getLocation();
    return new ChildFirstAppClassLoader(
        new URL[] {micrometerJar, testClasses},
        MicrometerCallbackGcCloseTest.class.getClassLoader());
  }

  private static URLClassLoader newMicrometerClassLoader() {
    URL micrometerJar = Metrics.class.getProtectionDomain().getCodeSource().getLocation();
    return new ChildFirstAppClassLoader(
        new URL[] {micrometerJar}, MicrometerCallbackGcCloseTest.class.getClassLoader());
  }

  private static class ChildFirstAppClassLoader extends URLClassLoader {

    private final ClassLoader micrometerLoader;

    ChildFirstAppClassLoader(URL[] urls, ClassLoader parent) {
      this(urls, parent, parent);
    }

    ChildFirstAppClassLoader(URL[] urls, ClassLoader parent, ClassLoader micrometerLoader) {
      super(urls, parent);
      this.micrometerLoader = micrometerLoader;
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
      synchronized (getClassLoadingLock(name)) {
        Class<?> loaded = findLoadedClass(name);
        if (loaded != null) {
          return loaded;
        }
        if (micrometerLoader != getParent() && name.startsWith("io.micrometer.")) {
          Class<?> type = micrometerLoader.loadClass(name);
          if (resolve) {
            resolveClass(type);
          }
          return type;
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
