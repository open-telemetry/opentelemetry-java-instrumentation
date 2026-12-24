/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v2_2.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.protocols.core.ProtocolMarshaller;

class AwsJsonProtocolFactoryAccessTest {

  @Test
  void resolvesJsonProtocolThroughSdkLoader() throws ReflectiveOperationException, IOException {
    String helperName = AwsJsonProtocolFactoryAccess.class.getName();
    URL helpers =
        AwsJsonProtocolFactoryAccess.class.getProtectionDomain().getCodeSource().getLocation();
    try (URLClassLoader loader =
        new URLClassLoader(new URL[] {helpers}, getClass().getClassLoader()) {
          @Override
          protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
              if (name.startsWith("software.amazon.awssdk.protocols.json.")) {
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
      Method createMarshaller = loader.loadClass(helperName).getDeclaredMethod("createMarshaller");
      createMarshaller.setAccessible(true);
      assertThat(createMarshaller.invoke(null)).isInstanceOf(ProtocolMarshaller.class);
    }
  }
}
