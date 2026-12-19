/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.micrometer.v1_5;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;

import io.micrometer.core.instrument.Metrics;
import io.opentelemetry.instrumentation.test.utils.GcUtils;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.net.URL;
import java.net.URLClassLoader;
import java.time.Duration;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class CallbackClassLoaderTest {

  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.micrometer-1.5";

  @RegisterExtension
  private static final AgentInstrumentationExtension testing =
      AgentInstrumentationExtension.create();

  @Test
  void callbacksDoNotRetainApplicationClassLoader()
      throws IOException, ReflectiveOperationException, InterruptedException, TimeoutException {
    WeakReference<ClassLoader> reference = registerAndRelease();

    GcUtils.awaitGc(reference, Duration.ofSeconds(10));

    testing.clearData();
    // Reading metrics forces a new collection after the previous exports have been cleared.
    assertThat(testing.metrics())
        .filteredOn(metric -> metric.getName().startsWith("isolated."))
        .isEmpty();
  }

  private WeakReference<ClassLoader> registerAndRelease()
      throws IOException, ReflectiveOperationException, InterruptedException, TimeoutException {
    URL micrometer = Metrics.class.getProtectionDomain().getCodeSource().getLocation();
    URL fixtures = IsolatedMeterRegistrar.class.getProtectionDomain().getCodeSource().getLocation();
    try (URLClassLoader loader =
        new MicrometerClassLoader(new URL[] {micrometer, fixtures}, getClass().getClassLoader())) {
      Class<?> registrar = loader.loadClass(IsolatedMeterRegistrar.class.getName());
      assertThat(registrar.getClassLoader()).isSameAs(loader);
      Runnable record = (Runnable) registrar.getMethod("register").invoke(null);

      // Record new values after GC so earlier exports cannot satisfy the liveness check.
      GcUtils.awaitGc(Duration.ofSeconds(10));
      record.run();
      testing.waitAndAssertMetrics(
          INSTRUMENTATION_NAME,
          metric ->
              metric
                  .hasName("isolated.gauge")
                  .hasDoubleGaugePointsSatisfying(point -> point.hasValue(42)),
          metric ->
              metric
                  .hasName("isolated.time")
                  .hasDoubleGaugePointsSatisfying(point -> point.hasValue(42)),
          metric ->
              metric
                  .hasName("isolated.counter")
                  .hasDoubleSumPointsSatisfying(point -> point.hasValue(42)),
          metric ->
              metric
                  .hasName("isolated.timer.count")
                  .hasLongSumPointsSatisfying(point -> point.hasValue(42)),
          metric ->
              metric
                  .hasName("isolated.timer.sum")
                  .hasDoubleSumPointsSatisfying(point -> point.hasValue(42)),
          metric ->
              metric
                  .hasName("isolated.long_task.active")
                  .hasLongSumPointsSatisfying(point -> point.hasValue(1)),
          metric ->
              metric
                  .hasName("isolated.long_task.duration")
                  .hasDoubleSumPointsSatisfying(point ->
                      point.satisfies(pointData -> assertThat(pointData.getValue()).isPositive())),
          metric ->
              metric
                  .hasName("isolated.custom.value")
                  .hasDoubleGaugePointsSatisfying(point -> point.hasValue(42)));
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
