/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;
import static org.assertj.core.api.Assertions.assertThat;

import com.openai.models.responses.ResponseCreateParams;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class ResponseServiceOverloadsTest {

  @Test
  void resolvesStructuredTypesThroughSdkLoader() throws ReflectiveOperationException, IOException {
    Assumptions.assumeTrue(testLatestDeps(), "Structured responses require SDK 2.x");

    String helperName = ResponseServiceOverloads.class.getName();
    URL helpers =
        ResponseServiceOverloads.class.getProtectionDomain().getCodeSource().getLocation();
    try (URLClassLoader loader =
        new URLClassLoader(new URL[] {helpers}, getClass().getClassLoader()) {
          @Override
          protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
              if (name.startsWith("com.openai.models.responses.Structured")) {
                throw new ClassNotFoundException(name);
              }
              if (name.equals(helperName)) {
                Class<?> type = findLoadedClass(name);
                if (type == null) {
                  type = findClass(name);
                }
                if (resolve) {
                  resolveClass(type);
                }
                return type;
              }
              return super.loadClass(name, resolve);
            }
          }
        }) {
      Class<?> structuredParams =
          Class.forName(
              "com.openai.models.responses.StructuredResponseCreateParams",
              false,
              ResponseCreateParams.class.getClassLoader());
      Method isStructuredParams =
          loader.loadClass(helperName).getDeclaredMethod("isStructuredParams", Class.class);
      isStructuredParams.setAccessible(true);
      assertThat(isStructuredParams.invoke(null, structuredParams)).isEqualTo(true);
      assertThat(isStructuredParams.invoke(null, ResponseCreateParams.class)).isEqualTo(false);
    }
  }
}
